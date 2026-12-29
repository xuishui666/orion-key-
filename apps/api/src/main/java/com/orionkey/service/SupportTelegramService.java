package com.orionkey.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orionkey.constant.ErrorCode;
import com.orionkey.entity.SupportMessage;
import com.orionkey.exception.BusinessException;
import com.orionkey.repository.SupportConversationRepository;
import com.orionkey.repository.SupportMessageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class SupportTelegramService {
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final SupportMessageRepository messages;
    private final SupportConversationRepository conversations;
    private final SupportService supportService;

    @Value("${support.telegram.bot-token:}")
    private String botToken;
    @Value("${support.telegram.chat-id:}")
    private String chatId;
    @Value("${support.telegram.webhook-secret:}")
    private String webhookSecret;
    @Value("${support.telegram.webhook-url:}")
    private String webhookUrl;

    private volatile boolean webhookReady;

    public boolean enabled() {
        return !botToken.isBlank() && !chatId.isBlank() && !webhookSecret.isBlank()
                && webhookUrl.startsWith("https://");
    }

    public boolean validSecret(String supplied) {
        return enabled() && supplied != null && MessageDigest.isEqual(
                webhookSecret.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8));
    }

    @Scheduled(initialDelay = 10_000, fixedDelay = 300_000)
    public void ensureWebhook() {
        if (!enabled() || webhookReady) return;
        try {
            JsonNode response = restTemplate.postForObject(api("setWebhook"), Map.of(
                    "url", webhookUrl,
                    "secret_token", webhookSecret,
                    "allowed_updates", List.of("message")
            ), JsonNode.class);
            webhookReady = response != null && response.path("ok").asBoolean(false);
            if (!webhookReady) log.warn("Support Telegram webhook registration was rejected");
        } catch (Exception e) {
            log.warn("Support Telegram webhook registration failed: {}", e.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelay = 15_000)
    public void sendPendingNotifications() {
        if (!enabled() || !webhookReady) return;
        List<SupportMessage> pending = messages
                .findTop10BySenderAndTelegramMessageIdIsNullAndNextNotifyAtBeforeOrderByCreatedAtAsc(
                        SupportMessage.Sender.CUSTOMER, LocalDateTime.now());
        for (SupportMessage message : pending) {
            try {
                String conversationId = message.getConversationId().toString().replace("-", "")
                        .substring(0, 12).toUpperCase(Locale.ROOT);
                StringBuilder header = new StringBuilder("客服会话 #").append(conversationId);
                conversations.findById(message.getConversationId()).ifPresent(c -> {
                    if (c.getOrderReference() != null && !c.getOrderReference().isBlank())
                        header.append("\n订单：").append(c.getOrderReference().replaceAll("[\\p{Cntrl}]", " "));
                    if (c.getEmail() != null && !c.getEmail().isBlank())
                        header.append("\n邮箱：").append(c.getEmail().replaceAll("[\\p{Cntrl}]", " "));
                });
                String notice = header + "\n\n" + message.getText().substring(0, Math.min(300, message.getText().length()))
                        + "\n\n请直接回复这条消息";
                Long previousId = messages
                        .findTopByConversationIdAndSenderAndTelegramMessageIdIsNotNullOrderByCreatedAtDesc(
                                message.getConversationId(), SupportMessage.Sender.CUSTOMER)
                        .map(SupportMessage::getTelegramMessageId).orElse(null);
                Map<String, Object> replyParameters = previousId == null ? null : Map.of(
                        "message_id", previousId, "allow_sending_without_reply", true);
                JsonNode response;
                if (message.isHasImage()) {
                    var image = supportService.notificationImageData(message);
                    boolean webp = "image/webp".equals(image.contentType());
                    var form = new LinkedMultiValueMap<String, Object>();
                    form.add("chat_id", chatId);
                    form.add("caption", notice);
                    if (replyParameters != null)
                        form.add("reply_parameters", objectMapper.writeValueAsString(replyParameters));
                    HttpHeaders headers = new HttpHeaders();
                    headers.setContentType(MediaType.parseMediaType(image.contentType()));
                    String filename = webp ? "image.webp" : "image." + ("image/png".equals(image.contentType()) ? "png" : "jpg");
                    form.add(webp ? "document" : "photo", new HttpEntity<>(new ByteArrayResource(image.data()) {
                        @Override public String getFilename() { return filename; }
                    }, headers));
                    response = restTemplate.postForObject(api(webp ? "sendDocument" : "sendPhoto"), form, JsonNode.class);
                } else {
                    var body = new HashMap<String, Object>();
                    body.put("chat_id", chatId);
                    body.put("text", notice);
                    if (replyParameters != null) body.put("reply_parameters", replyParameters);
                    response = restTemplate.postForObject(api("sendMessage"), body, JsonNode.class);
                }
                if (response == null || !response.path("ok").asBoolean(false)
                        || !response.path("result").path("message_id").canConvertToLong()) {
                    throw new IllegalStateException("Telegram rejected support notification");
                }
                message.setTelegramMessageId(response.path("result").path("message_id").asLong());
                message.setNextNotifyAt(null);
            } catch (Exception e) {
                message.setNextNotifyAt(LocalDateTime.now().plusMinutes(2));
                log.warn("Support Telegram notification failed for message {}: {}",
                        message.getId(), e.getClass().getSimpleName());
            }
            messages.save(message);
        }
    }

    public void acceptUpdate(JsonNode update) {
        if (!enabled()) return;
        JsonNode telegramMessage = update.path("message");
        if (!chatId.equals(telegramMessage.path("chat").path("id").asText())) return;
        if (!chatId.equals(telegramMessage.path("from").path("id").asText())) return;
        JsonNode replyId = telegramMessage.path("reply_to_message").path("message_id");
        JsonNode updateId = update.path("update_id");
        JsonNode text = telegramMessage.path("text");
        if (!updateId.canConvertToLong()) return;
        if (!replyId.canConvertToLong()) {
            explainReply(telegramMessage, "请直接回复一条客服通知，以便找到对应的访客会话。");
            return;
        }
        JsonNode photos = telegramMessage.path("photo");
        JsonNode document = telegramMessage.path("document");
        JsonNode image = photos.isArray() && photos.size() > 0 ? photos.get(photos.size() - 1)
                : document.path("mime_type").asText().matches("image/(jpeg|png|webp)") ? document : null;
        if (image != null) {
            try {
                long size = image.path("file_size").asLong(0);
                if (size > SupportService.MAX_IMAGE_BYTES) {
                    explainReply(telegramMessage, "图片大小须在 3 MB 以内。");
                    return;
                }
                byte[] data = downloadImage(image.path("file_id").asText());
                if (!supportService.telegramImageReply(replyId.asLong(), updateId.asLong(),
                        telegramMessage.path("caption").asText(), data)) {
                    explainReply(telegramMessage, "找不到对应的客服通知，请回复最近一条通知。");
                }
            } catch (BusinessException e) {
                explainReply(telegramMessage, e.getMessage());
            }
            return;
        }
        if (!document.isMissingNode()) {
            explainReply(telegramMessage, "仅支持 3 MB 以内的 JPG、PNG、WebP 图片。");
            return;
        }
        if (!text.isTextual()) return;
        String reply = text.asText().trim();
        if (reply.isEmpty() || reply.length() > 2000) {
            explainReply(telegramMessage, "回复内容需为 1 到 2000 字。");
            return;
        }
        if (!supportService.telegramReply(replyId.asLong(), updateId.asLong(), reply)) {
            explainReply(telegramMessage, "找不到对应的客服通知，请回复最近一条通知。");
        }
    }

    private byte[] downloadImage(String fileId) {
        if (fileId.isBlank()) throw new IllegalArgumentException("Missing Telegram file id");
        JsonNode response;
        try {
            response = restTemplate.postForObject(api("getFile"), Map.of("file_id", fileId), JsonNode.class);
        } catch (RestClientException e) {
            throw new IllegalStateException("Telegram getFile failed");
        }
        if (response == null || !response.path("ok").asBoolean(false)) {
            throw new IllegalStateException("Telegram getFile failed");
        }
        JsonNode file = response.path("result");
        if (file.path("file_size").asLong(0) > SupportService.MAX_IMAGE_BYTES) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "图片大小须在 3 MB 以内");
        }
        String path = file.path("file_path").asText();
        if (!path.matches("[A-Za-z0-9_./-]+") || path.contains("..")) {
            throw new IllegalStateException("Invalid Telegram file path");
        }
        byte[] data;
        try {
            data = restTemplate.execute(URI.create("https://api.telegram.org/file/bot" + botToken + "/" + path),
                    HttpMethod.GET, null, result -> result.getBody().readNBytes(SupportService.MAX_IMAGE_BYTES + 1));
        } catch (RestClientException e) {
            throw new IllegalStateException("Telegram file download failed");
        }
        if (data == null) throw new IllegalStateException("Telegram file download failed");
        return data;
    }

    public boolean notifyDeliveryFailure(String text) {
        if (botToken.isBlank() || chatId.isBlank()) return false;
        try {
            JsonNode response = restTemplate.postForObject(api("sendMessage"),
                    Map.of("chat_id", chatId, "text", text), JsonNode.class);
            return response != null && response.path("ok").asBoolean();
        } catch (Exception e) {
            log.warn("Telegram delivery alert failed: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    private void explainReply(JsonNode message, String reason) {
        try {
            restTemplate.postForObject(api("sendMessage"), Map.of(
                    "chat_id", chatId,
                    "reply_to_message_id", message.path("message_id").asLong(),
                    "text", reason
            ), JsonNode.class);
        } catch (Exception e) {
            log.warn("Support Telegram reply hint failed: {}", e.getClass().getSimpleName());
        }
    }

    private String api(String method) {
        return "https://api.telegram.org/bot" + botToken + "/" + method;
    }
}
