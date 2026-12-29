"use client"

import { useState } from "react"
import { toast } from "sonner"
import { useLocale } from "@/lib/context"
import { adminTxidReviewApi } from "@/services/api"
import type { UnmatchedTransaction } from "@/types"

function display(value: unknown) {
  return typeof value === "string" || typeof value === "number" ? String(value) : "—"
}

export function PendingTransfers({ onChange }: { onChange: () => void }) {
  const { t } = useLocale()
  const [rows, setRows] = useState<UnmatchedTransaction[] | null>(null)
  const [page, setPage] = useState(1)
  const [total, setTotal] = useState(0)
  const [busy, setBusy] = useState(false)
  const [failed, setFailed] = useState(false)

  async function load(next = 1) {
    setBusy(true)
    setFailed(false)
    try {
      const result = await adminTxidReviewApi.getList({ status: "PENDING_REVIEW", page: next, page_size: 5 })
      if (!Array.isArray(result.list) || result.list.some(r => !r || typeof r.id !== "string" || r.status !== "PENDING_REVIEW")) {
        throw new Error("Invalid pending transfer")
      }
      setPage(next)
      setTotal(result.pagination.total)
      setRows(result.list)
    } catch {
      setRows(null)
      setFailed(true)
    } finally {
      setBusy(false)
    }
  }

  async function decide(row: UnmatchedTransaction, approve: boolean) {
    const reason = approve ? "" : window.prompt(t("admin.txidRejectReasonLabel"))?.trim()
    if (reason == null) return
    if (!approve && !reason) {
      toast.error(t("admin.txidRejectReasonRequired"))
      return
    }
    const message = approve ? t("admin.txidApproveConfirm") + " " + t("admin.txidApproveHint") : t("admin.txidRejectConfirm")
    if (!window.confirm([message, display(row.order_id), display(row.txid)].join("\n"))) return
    setBusy(true)
    try {
      if (approve) await adminTxidReviewApi.approve(row.id)
      else await adminTxidReviewApi.reject(row.id, reason)
      toast.success(t(approve ? "admin.txidApproveSuccess" : "admin.txidRejectSuccess"))
      onChange()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : t("admin.txidActionFailed"))
    } finally {
      await load()
    }
  }

  return (
    <details className="rounded-lg border p-3 text-sm" onToggle={e => {
      if (e.currentTarget.open && !busy) void load()
    }}>
      <summary className="cursor-pointer">USDT · {t("admin.txidPendingReview")}</summary>
      {busy ? <p>{t("admin.txidProcessing")}</p> : failed ? (
        <button type="button" className="mt-2 underline" onClick={() => load()}>{t("admin.pageFailed")} {t("common.retry")}</button>
      ) : rows?.length === 0 ? <p>{t("admin.txidNoRecords")}</p> : rows?.map(row => (
        <div key={row.id} className="mt-3 space-y-2 break-all border-t pt-3">
          <p>{t("admin.txidOrderId")} · {display(row.order_id)}</p>
          <p>TXID · {display(row.txid)} · {display(row.chain)}</p>
          <p>{t("admin.txidExpected")} {display(row.expected_amount)} USDT / {t("admin.txidOnChain")} {display(row.on_chain_amount)} USDT</p>
          <p>{t("admin.txidFrom")} · {display(row.on_chain_from)}</p>
          <p>{t("admin.txidTo")} · {display(row.on_chain_to)}</p>
          <p>{t("admin.txidVerifyReason")} · {display(row.verify_reason)}</p>
          <button type="button" className="rounded border px-3 py-2 disabled:opacity-40"
            disabled={typeof row.order_id !== "string" || !row.order_id || typeof row.txid !== "string" || !row.txid}
            onClick={() => decide(row, true)}>{t("admin.txidApproveLabel")}</button>
          <button type="button" className="ml-3 rounded border px-3 py-2 text-destructive"
            onClick={() => decide(row, false)}>{t("admin.txidRejectLabel")}</button>
        </div>
      ))}
      {!busy && !failed && (page > 1 || total > 5) && (
        <div className="mt-3 flex gap-3">
          <button type="button" disabled={page <= 1} onClick={() => load(page - 1)}>{t("admin.prevPage")}</button>
          <span>{page} / {Math.ceil(total / 5)}</span>
          <button type="button" disabled={page * 5 >= total} onClick={() => load(page + 1)}>{t("admin.nextPage")}</button>
        </div>
      )}
    </details>
  )
}
