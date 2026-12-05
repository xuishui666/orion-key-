"use client"

import { useState, useMemo } from "react"
import Link from "next/link"
import { ArcadeField } from "./arcade-field"
import { Search } from "lucide-react"
import { useLocale, useSearch, useSiteConfig } from "@/lib/context"
import { ProductCard } from "@/components/store/product-card"
import { HomeAnnouncement } from "@/components/store/home-announcement"
import { cn } from "@/lib/utils"
import type { ProductCard as ProductCardType, Category } from "@/types"

interface HomeContentProps {
  products: ProductCardType[]
  categories: Category[]
  noticeTitle?: string
  noticeBody?: string
  noticeFont?: string
  noticeSize?: string
  noticeColor?: string
}

export function HomeContent({ products, categories,
  noticeTitle, noticeBody, noticeFont, noticeSize, noticeColor }: HomeContentProps) {
  const { t, locale } = useLocale()
  const zh = locale === "zh"
  const { config } = useSiteConfig()
  const { searchQuery, sortBy, inStockOnly, priceMin, priceMax } = useSearch()

  const [selectedCategory, setSelectedCategory] = useState<string | null>(null)

  const filteredProducts = useMemo(() => {
    let result = [...products]

    if (selectedCategory) {
      result = result.filter((p) => p.category_id === selectedCategory)
    }
    if (searchQuery.trim()) {
      const q = searchQuery.toLowerCase()
      result = result.filter((p) => p.title.toLowerCase().includes(q))
    }
    if (inStockOnly) {
      result = result.filter((p) => p.stock_available > 0)
    }

    const min = Number.parseFloat(priceMin)
    const max = Number.parseFloat(priceMax)
    if (!Number.isNaN(min)) result = result.filter((p) => p.base_price >= min)
    if (!Number.isNaN(max)) result = result.filter((p) => p.base_price <= max)

    switch (sortBy) {
      case "hot":
        result.sort((a, b) => ((b.sales_count ?? 0) + (b.initial_sales ?? 0)) - ((a.sales_count ?? 0) + (a.initial_sales ?? 0)))
        break
      case "price_low":
        result.sort((a, b) => a.base_price - b.base_price)
        break
      case "price_high":
        result.sort((a, b) => b.base_price - a.base_price)
        break
      case "new":
        result.sort(
          (a, b) =>
            new Date(b.created_at ?? 0).getTime() - new Date(a.created_at ?? 0).getTime()
        )
        break
    }

    return result
  }, [products, selectedCategory, searchQuery, sortBy, inStockOnly, priceMin, priceMax])

  return (
    <div className="mx-auto w-full max-w-7xl 2xl:max-w-[1600px] flex flex-col gap-6">
      <section className="orion-hero">
        <ArcadeField />
        <div className="orion-arcade-content relative z-10">
          <p className="text-sm font-semibold tracking-wide text-primary">{config?.site_name || "Orion Key"}</p>
          <h1 className="orion-arcade-title">
            {zh ? <>数字商品<span>即买即用</span></> : <>Digital goods<span>Ready to use</span></>}
          </h1>
          <p className="mt-4 text-muted-foreground">
            {zh ? "浏览商品，选择规格并下单。" : "Browse products, choose an option, and place your order."}
          </p>
          <div className="mt-7 flex flex-wrap gap-2">
            <a href="#catalog" className="orion-arcade-action bg-primary px-4 py-2.5 font-semibold text-primary-foreground hover:bg-primary/90">
              {zh ? "浏览商品 ↓" : "Browse products ↓"}
            </a>
            <Link href="/order/query" className="rounded-lg border border-border bg-card px-4 py-2.5 font-semibold hover:border-primary">
              {t("nav.orders")}
            </Link>
          </div>
        </div>
      </section>
      <HomeAnnouncement
        title={noticeTitle ?? "公告"}
        body={noticeBody ?? ""}
        font={noticeFont}
        size={noticeSize}
        color={noticeColor}
        groupUrl={config?.contact_telegram_group}
        groupLabel={t("home.joinTelegram")}
      />

      {/* Controls */}
      <div id="catalog" className="orion-catalog flex scroll-mt-24 flex-col gap-4">
        <h2 className="text-2xl font-bold">{zh ? "商品目录" : "Product catalog"}</h2>
        {/* Category tabs */}
        <div className="flex flex-wrap items-center gap-2">
          <button
            aria-pressed={selectedCategory === null} onClick={() => setSelectedCategory(null)}
            className={cn(
              "rounded-lg px-3.5 py-1.5 text-sm font-semibold transition-all duration-200",
              selectedCategory === null
                ? "bg-primary text-primary-foreground shadow-sm"
                : "bg-muted text-muted-foreground hover:bg-accent hover:text-accent-foreground"
            )}
          >
            {t("home.allCategories")}
          </button>
          {categories.map((cat) => (
            <button
              key={cat.id} aria-pressed={selectedCategory === cat.id}
              onClick={() =>
                setSelectedCategory(cat.id === selectedCategory ? null : cat.id)
              }
              className={cn(
                "rounded-lg px-3.5 py-1.5 text-sm font-semibold transition-all duration-200",
                selectedCategory === cat.id
                  ? "bg-primary text-primary-foreground shadow-sm"
                  : "bg-muted text-muted-foreground hover:bg-accent hover:text-accent-foreground"
              )}
            >
              {cat.name}
            </button>
          ))}
        </div>
      </div>

      {/* Product Grid */}
      {filteredProducts.length > 0 ? (
        <div className="grid grid-cols-1 gap-6 md:grid-cols-2 lg:grid-cols-3 lg:gap-5">
          {filteredProducts.map((product) => (
            <ProductCard key={product.id} product={product} />
          ))}
        </div>
      ) : (
        <div className="flex flex-col items-center justify-center py-24 text-muted-foreground">
          <Search className="mb-3 h-10 w-10 opacity-20" />
          <p className="text-sm">{t("home.noProducts")}</p>
        </div>
      )}
    </div>
  )
}
