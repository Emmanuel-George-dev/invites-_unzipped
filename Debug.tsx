import { useEffect, useState } from "react";
import { Link } from "wouter";
import { ArrowLeft, Bug, RefreshCw } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { EmptyState, ResultChip } from "@/components/common";
import { useToast } from "@/hooks/use-toast";
import { InviteManager } from "@/lib/native";
import type { DebugPage } from "@/lib/types";

/**
 * DEBUG BUILDS ONLY (route exists only when DEV_TOOLS is true, and the native method rejects in
 * release builds). Shows what the last account really saw: the final URL and the page text the
 * classifier used.
 */
export default function Debug() {
  const { toast } = useToast();
  const [page, setPage] = useState<DebugPage | null | undefined>(undefined);

  async function load() {
    try {
      const r = await InviteManager.getDebug();
      setPage(r.page);
    } catch (e) {
      setPage(null);
      toast({ title: "Debug view unavailable", description: String((e as Error).message).slice(0, 140), variant: "destructive" });
    }
  }

  useEffect(() => {
    load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  return (
    <div>
      <Link href="/settings" className="mb-2 inline-flex items-center gap-1 text-sm font-semibold text-muted-foreground" data-testid="link-back-settings">
        <ArrowLeft className="h-4 w-4" /> Settings
      </Link>
      <div className="flex items-start justify-between gap-3">
        <div>
          <h1 className="font-display text-xl font-extrabold">Last page</h1>
          <p className="mt-1 text-sm text-muted-foreground">What the classifier saw for the last processed account.</p>
        </div>
        <Button size="sm" variant="secondary" onClick={load} data-testid="button-refresh-debug">
          <RefreshCw className="h-3.5 w-3.5" />
          Refresh
        </Button>
      </div>

      <div className="mt-4">
        {page === undefined ? (
          <Skeleton className="h-40 w-full rounded-xl" />
        ) : page === null ? (
          <EmptyState icon={Bug} title="Nothing recorded yet" body="Run an invite once in this debug build; the final URL and page text of the last account show up here." />
        ) : (
          <div className="space-y-3">
            <div className="rounded-xl border border-card-border bg-card p-3.5">
              <div className="flex items-center justify-between gap-3">
                <p className="truncate text-sm font-semibold">{page.label}</p>
                <ResultChip status={page.status} />
              </div>
              <p className="mt-1 text-xs text-muted-foreground">{new Date(page.at).toLocaleString()}</p>
              <p className="mt-2 break-all font-mono text-xs text-foreground" data-testid="text-debug-url">
                {page.url}
              </p>
            </div>
            <div className="rounded-xl border border-card-border bg-card p-3.5">
              <p className="text-[11px] font-semibold uppercase tracking-wider text-muted-foreground">Page text</p>
              <pre className="mt-2 max-h-[50vh] overflow-auto whitespace-pre-wrap break-words font-mono text-[11px] leading-relaxed text-foreground" data-testid="text-debug-page">
                {page.text}
              </pre>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
