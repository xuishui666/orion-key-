import type { ReactNode } from "react"
import AdminShell from "./admin-shell"

// Keep admin HTML and RSC responses out of shared caches across releases.
export const dynamic = "force-dynamic"

export default function AdminLayout({ children }: { children: ReactNode }) {
  return <AdminShell>{children}</AdminShell>
}
