"use client"

import Link from "next/link"
import { useLocale } from "@/lib/context"

export default function AdminError({ reset }: { reset: () => void }) {
  const { t } = useLocale()
  return (
    <section role="alert" className="rounded-xl border border-border bg-card p-8 text-center">
      <p className="font-medium">{t("admin.pageFailed")}</p>
      <div className="mt-5 flex items-center justify-center gap-5 text-sm">
        <button type="button" onClick={reset} className="rounded-lg bg-primary px-4 py-2 text-primary-foreground">
          {t("common.retry")}
        </button>
        <Link href="/admin/dashboard" className="text-primary hover:underline">{t("admin.dashboard")}</Link>
      </div>
    </section>
  )
}
