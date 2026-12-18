import { lazy, Suspense } from "react";
import { QueryClientProvider } from "@tanstack/react-query";
import { Route, Router, Switch } from "wouter";
import { useHashLocation } from "wouter/use-hash-location";
import { Toaster } from "@/components/ui/toaster";
import { Layout } from "@/components/Layout";
import { useTheme } from "@/hooks/useTheme";
import { queryClient } from "@/lib/query";
import { DEV_TOOLS } from "@/lib/devtools";
import Accounts from "@/pages/Accounts";
import History from "@/pages/History";
import NotFound from "@/pages/NotFound";
import Run from "@/pages/Run";
import Settings from "@/pages/Settings";

// Debug builds only: the module (and the native debug calls it makes) is left out of release bundles.
const Debug = DEV_TOOLS ? lazy(() => import("@/pages/Debug")) : null;
const Logs = DEV_TOOLS ? lazy(() => import("@/pages/Logs")) : null;

export default function App() {
  useTheme(); // applies the stored light/dark choice before the first paint of the shell
  return (
    <QueryClientProvider client={queryClient}>
      <Router hook={useHashLocation}>
        <Layout>
          <Switch>
            <Route path="/" component={Run} />
            <Route path="/accounts" component={Accounts} />
            <Route path="/history" component={History} />
            <Route path="/settings" component={Settings} />
            {Debug && (
              <Route path="/debug">
                <Suspense fallback={null}>
                  <Debug />
                </Suspense>
              </Route>
            )}
            {Logs && (
              <Route path="/logs">
                <Suspense fallback={null}>
                  <Logs />
                </Suspense>
              </Route>
            )}
            <Route component={NotFound} />
          </Switch>
        </Layout>
      </Router>
      <Toaster />
    </QueryClientProvider>
  );
}
