"use client"

import { Children, type ReactNode } from "react"
import ReactMarkdown from "react-markdown"
import { useLocale } from "@/lib/context"
import type { ProductDetail } from "@/types"

// Only transform text. Existing Markdown links and inline code stay intact.
function linkText(children: ReactNode) {
  return Children.map(children, child => {
    if (typeof child !== "string") return child
    return child.split(/(https?:\/\/[^\s<>"，。！？、；（）【】]+)/giu).map((part, index) => {
      if (index % 2 === 0) return part
      const url = part.replace(/[.,;!]+$/, "")
      try { new URL(url) } catch { return part }
      return (
        <span key={index}>
          <a href={url} className="text-primary underline underline-offset-4" target="_blank" rel="noopener noreferrer">{url}</a>
          {part.slice(url.length)}
        </span>
      )
    })
  })
}

export function ProductDescription({ product }: { product: ProductDetail }) {
  const { t } = useLocale()

  return (
    <div className="mt-12">
      <div className="mb-6 flex items-center gap-2 border-b border-border pb-3">
        <svg className="h-5 w-5 text-primary" fill="none" stroke="currentColor" viewBox="0 0 24 24">
          <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M9 12h6m-6 4h6m2 5H7a2 2 0 01-2-2V5a2 2 0 012-2h5.586a1 1 0 01.707.293l5.414 5.414a1 1 0 01.293.707V19a2 2 0 01-2 2z" />
        </svg>
        <h2 className="text-lg font-bold text-foreground">
          {t("product.description")}
        </h2>
      </div>

      {product.detail_md ? (
        <div className="prose prose-sm max-w-none text-muted-foreground [overflow-wrap:anywhere] dark:prose-invert prose-p:whitespace-pre-line">
          <ReactMarkdown components={{
            p: ({ children }) => <p>{linkText(children)}</p>,
            li: ({ children }) => <li>{linkText(children)}</li>,
          }}>{product.detail_md}</ReactMarkdown>
        </div>
      ) : (
        <p className="whitespace-pre-line text-sm text-muted-foreground [overflow-wrap:anywhere]">{linkText(product.description)}</p>
      )}
    </div>
  )
}
