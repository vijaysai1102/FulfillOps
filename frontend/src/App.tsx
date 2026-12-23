import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { lazy, type ReactNode, Suspense, useState } from "react";
import { BrowserRouter, Navigate, Route, Routes } from "react-router";
import { Layout } from "./components/Layout";
import { Empty, Loading } from "./components/ui";
import { ApiError } from "./lib/api";
import { SessionProvider, useSession } from "./lib/session";
import type { Permission } from "./lib/types";
import { SignInPage } from "./pages/SignInPage";

const OverviewPage = lazy(() => import("./pages/OverviewPage"));
const CatalogPage = lazy(() => import("./pages/CatalogPage"));
const InventoryPage = lazy(() => import("./pages/InventoryPage"));
const OrdersPage = lazy(() => import("./pages/OrdersPage"));
const OrderDetailPage = lazy(() => import("./pages/OrderDetailPage"));
const CreateOrderPage = lazy(() => import("./pages/CreateOrderPage"));
const FulfillmentPage = lazy(() => import("./pages/FulfillmentPage"));
const AdministrationPage = lazy(() => import("./pages/AdministrationPage"));
const ProfilePage = lazy(() => import("./pages/ProfilePage"));

const MAX_RETRIES = 2;
const STALE_TIME_MS = 5_000;

export function createQueryClient() {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: STALE_TIME_MS,
        // A 4xx answer will not change by asking again.
        retry: (failures, error) => failures < MAX_RETRIES && !(error instanceof ApiError && error.status >= 400 && error.status < 500),
      },
    },
  });
}

export function App() {
  const [queryClient] = useState(createQueryClient);
  return (
    <QueryClientProvider client={queryClient}>
      <SessionProvider><BrowserRouter><AppRoutes /></BrowserRouter></SessionProvider>
    </QueryClientProvider>
  );
}

function Guard({ permission, children }: { permission: Permission; children: ReactNode }) {
  return useSession().can(permission) ? children : <Empty>Your role does not include access to this page.</Empty>;
}

export function AppRoutes() {
  const { user, can } = useSession();
  if (!user) return <SignInPage />;
  return (
    <Suspense fallback={<Loading />}>
      <Routes>
        <Route element={<Layout />}>
          <Route index element={<Navigate to={can("report:read") ? "/overview" : "/orders"} replace />} />
          <Route path="overview" element={<Guard permission="report:read"><OverviewPage /></Guard>} />
          <Route path="catalog" element={<CatalogPage />} />
          <Route path="inventory" element={<Guard permission="inventory:read"><InventoryPage /></Guard>} />
          <Route path="orders" element={<OrdersPage />} />
          <Route path="orders/new" element={<Guard permission="order:create"><CreateOrderPage /></Guard>} />
          <Route path="orders/:orderId" element={<OrderDetailPage />} />
          <Route path="fulfillment" element={<Guard permission="fulfillment:read"><FulfillmentPage /></Guard>} />
          <Route path="administration" element={<Guard permission="user:manage"><AdministrationPage /></Guard>} />
          <Route path="profile" element={<ProfilePage />} />
          <Route path="*" element={<Empty>This page does not exist.</Empty>} />
        </Route>
      </Routes>
    </Suspense>
  );
}
