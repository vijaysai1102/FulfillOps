import { Boxes, ClipboardList, LayoutDashboard, LogOut, Menu, Package, ShieldCheck, Truck, UserRound, X } from "lucide-react";
import { useState } from "react";
import { NavLink, Outlet } from "react-router";
import { humanize } from "../lib/format";
import { useSession } from "../lib/session";
import type { Permission } from "../lib/types";

const NAVIGATION: { to: string; label: string; icon: typeof Package; permission?: Permission }[] = [
  { to: "/overview", label: "Overview", icon: LayoutDashboard, permission: "report:read" },
  { to: "/orders", label: "Orders", icon: ClipboardList },
  { to: "/catalog", label: "Product catalog", icon: Package },
  { to: "/inventory", label: "Inventory", icon: Boxes, permission: "inventory:read" },
  { to: "/fulfillment", label: "Fulfillment", icon: Truck, permission: "fulfillment:read" },
  { to: "/administration", label: "Administration", icon: ShieldCheck, permission: "user:manage" },
];

export function Layout() {
  const { user, can, signOut } = useSession();
  const [menuOpen, setMenuOpen] = useState(false);
  return (
    <div className="min-h-dvh lg:grid lg:grid-cols-[15rem_1fr]">
      <a href="#main" className="sr-only focus:not-sr-only focus:absolute focus:z-50 focus:bg-surface focus:p-2">Skip to content</a>
      <aside className="border-b border-line bg-surface lg:sticky lg:top-0 lg:flex lg:h-dvh lg:flex-col lg:border-r lg:border-b-0">
        <div className="flex h-14 items-center justify-between px-4">
          <span className="flex items-center gap-2 text-base font-semibold"><img src="/favicon.svg" alt="" className="size-6" />FulfillOps</span>
          <button type="button" className="rounded p-2 hover:bg-raised lg:hidden" aria-label={menuOpen ? "Close menu" : "Open menu"} aria-expanded={menuOpen} onClick={() => setMenuOpen(!menuOpen)}>
            {menuOpen ? <X aria-hidden className="size-5" /> : <Menu aria-hidden className="size-5" />}
          </button>
        </div>
        <div className={`${menuOpen ? "flex" : "hidden"} flex-1 flex-col justify-between gap-4 p-2 lg:flex`}>
          <nav aria-label="Main" className="grid gap-0.5">
            {NAVIGATION.filter((item) => !item.permission || can(item.permission)).map(({ to, label, icon: Icon }) => (
              <NavLink key={to} to={to} onClick={() => setMenuOpen(false)} className={({ isActive }) =>
                `flex min-h-10 items-center gap-2.5 rounded-md px-3 font-medium ${isActive ? "bg-accent-wash text-accent" : "text-muted hover:bg-raised hover:text-ink"}`}>
                <Icon aria-hidden className="size-4" />{label}
              </NavLink>
            ))}
          </nav>
          <div className="border-t border-line pt-2">
            <NavLink to="/profile" onClick={() => setMenuOpen(false)} className="flex items-center gap-2.5 rounded-md px-3 py-2 hover:bg-raised">
              <UserRound aria-hidden className="size-4 shrink-0 text-muted" />
              <span className="min-w-0"><span className="block truncate font-medium">{user?.fullName}</span>
                <span className="block truncate text-xs text-muted">{user?.roles.map(humanize).join(", ")}</span></span>
            </NavLink>
            <button type="button" onClick={() => void signOut()} className="flex min-h-10 w-full items-center gap-2.5 rounded-md px-3 text-muted hover:bg-raised hover:text-ink">
              <LogOut aria-hidden className="size-4" />Sign out
            </button>
          </div>
        </div>
      </aside>
      <main id="main" className="min-w-0 p-4 lg:p-6"><Outlet /></main>
    </div>
  );
}
