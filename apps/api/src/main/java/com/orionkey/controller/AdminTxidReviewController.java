package com.orionkey.controller;

import com.orionkey.annotation.LogOperation;
import com.orionkey.common.ApiResponse;
import com.orionkey.common.PageResult;
import com.orionkey.constant.ErrorCode;
import com.orionkey.constant.OrderStatus;
import com.orionkey.context.RequestContext;
import com.orionkey.entity.Order;
import com.orionkey.entity.UnmatchedTransaction;
import com.orionkey.exception.BusinessException;
import com.orionkey.repository.OrderRepository;
import com.orionkey.repository.UnmatchedTransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@RestController
@RequestMapping("/admin/txid-reviews")
@RequiredArgsConstructor
public class AdminTxidReviewController {

    private final UnmatchedTransactionRepository unmatchedTransactionRepository;
    private final OrderRepository orderRepository;

    @GetMapping
    public ApiResponse<?> listTxidReviews(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(value = "page_size", defaultValue = "20") int pageSize) {

        PageRequest pageable = PageRequest.of(page - 1, pageSize);
        Page<UnmatchedTransaction> result = (status == null || status.isBlank())
                ? unmatchedTransactionRepository.findAllByOrderByCreatedAtDesc(pageable)
                : unmatchedTransactionRepository.findByStatusOrderByCreatedAtDesc(status, pageable);

        List<Map<String, Object>> items = new ArrayList<>();
        for (UnmatchedTransaction ut : result.getContent()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", ut.getId());
            item.put("order_id", ut.getOrderId());
            item.put("txid", ut.getTxid());
            item.put("chain", ut.getChain());
            item.put("on_chain_from", ut.getOnChainFrom());
            item.put("on_chain_to", ut.getOnChainTo());
            item.put("on_chain_amount", ut.getOnChainAmount());
            item.put("expected_amount", ut.getExpectedAmount());
            item.put("amount_diff", ut.getAmountDiff());
            item.put("source", ut.getSource());
            item.put("status", ut.getStatus());
            item.put("verify_reason", ut.getVerifyReason());
            item.put("submitted_at", ut.getSubmittedAt());
            item.put("reviewed_at", ut.getReviewedAt());
            items.add(item);
        }

        return ApiResponse.success(PageResult.of(items, page, pageSize, result.getTotalElements()));
    }

    @LogOperation(action = "txid.approve", targetType = "TXID_REVIEW", targetId = "#id", detail = "'通过TXID审核'")
    @Transactional
    @PostMapping("/{id}/approve")
    public ApiResponse<Void> approveTxidReview(@PathVariable UUID id) {
        UnmatchedTransaction ut = pendingReview(id);
        if (ut.getOrderId() == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "审核记录未关联订单");
        }
        Order order = orderRepository.findByIdForUpdate(ut.getOrderId())
                .filter(o -> o.getIsDeleted() == 0)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "关联订单不存在"));
        if (order.getStatus() != OrderStatus.PENDING && order.getStatus() != OrderStatus.EXPIRED) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "订单状态已变化，请刷新后核对");
        }
        if (orderRepository.findByUsdtTxId(ut.getTxid()).filter(o -> !o.getId().equals(order.getId())).isPresent()) {
            throw new BusinessException(ErrorCode.TXID_ALREADY_USED, "该 TXID 已被其他订单使用");
        }

        order.setStatus(OrderStatus.PAID);
        order.setPaidAt(LocalDateTime.now());
        order.setUsdtTxId(ut.getTxid());
        orderRepository.save(order);

        // 更新审核记录
        ut.setStatus("APPROVED");
        ut.setVerifyReason("人工审核通过");
        ut.setReviewerId(RequestContext.getUserId());
        ut.setReviewedAt(LocalDateTime.now());
        unmatchedTransactionRepository.save(ut);

        return ApiResponse.success();
    }

    @LogOperation(action = "txid.reject", targetType = "TXID_REVIEW", targetId = "#id", detail = "'拒绝TXID审核'")
    @Transactional
    @PostMapping("/{id}/reject")
    public ApiResponse<Void> rejectTxidReview(@PathVariable UUID id,
                                               @RequestBody Map<String, String> request) {
        UnmatchedTransaction ut = pendingReview(id);
        String reason = request.getOrDefault("reason", "人工审核拒绝");
        ut.setStatus("REJECTED");
        ut.setVerifyReason(reason);
        ut.setReviewerId(RequestContext.getUserId());
        ut.setReviewedAt(LocalDateTime.now());
        unmatchedTransactionRepository.save(ut);

        log.info("TXID review rejected: id={}, reason={}", id, reason);
        return ApiResponse.success();
    }

    private UnmatchedTransaction pendingReview(UUID id) {
        UnmatchedTransaction ut = unmatchedTransactionRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "审核记录不存在"));

        if (!"PENDING_REVIEW".equals(ut.getStatus())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "该记录状态不允许审核");
        }

        return ut;
    }
}
