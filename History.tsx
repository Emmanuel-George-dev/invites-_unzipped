import { useMemo, useState } from "react";
import { useLocation } from "wouter";
import { useQueryClient } from "@tanstack/react-query";
import { ChevronDown, History as HistoryIcon, RotateCcw, Trash2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { EmptyState, ResultChip } from "@/components/common";
import { ConfirmDialog } from "@/components/ConfirmDialog";
import { useToast } from "@/hooks/use-toast";
import { refreshStatus, useHistory } from "@/hooks/useInvite";
import { fmtDate, fmtDuration, hostOf, pathOf } from "@/lib/format";
import { InviteManager, isNative } from "@/lib/native";
import { failedIds, totalsOf, type RunSnapshot } from "@/lib/types";
import { cn } from "@/lib/utils";

function totalsLine(run: RunSnapshot) {
  const t = totalsOf(run);
  const parts = [
    { n: t.joined, label: "joined", className: "bg-emerald-500" },
    { n: t.already, label: "already", className: "bg-sky-500" },
    { n: t.loggedOut, label: "re-login", className: "bg-amber-500" },
    { n: t.failed, label: "failed", className: "bg-destructive" },
  ];
  return (
    <div className="mt-2 flex flex-wrap gap-x-3 gap-y-1">
      {parts.map((p) => (
        <span key={p.label} className="flex items-center gap-1.5 text-xs">
          <span className={cn("h-1.5 w-1.5 rounded-full", p.className)} />
          <span className="tabular font-mono font-semibold">{p.n}</span>
          <span className="text-muted-foreground">{p.label}</span>
        </span>
      ))}
    </div>
  );
}

export default function History() {
  const { toast } = useToast();
  const qc = useQueryClient();
  const [, navigate] = useLocation();
  const query = useHistory();
  const runs = useMemo(() => query.data?.runs ?? [], [query.data]);
  const [open, setOpen] = useState<Set<string>>(new Set());
  const [clearOpen, setClearOpen] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);

  function toggle(id: string) {
    setOpen((prev) => {
      const next = new Set(prev);
      next.has(id) ? next.delete(id) : next.add(id);
      return next;
    });
  }

  async function retry(run: RunSnapshot) {
    if (!isNative) return toast({ title: "Open the Android app to retry", variant: "destructive" });
    const ids = failedIds(run);
    if (!ids.length) return toast({ title: "Nothing to retry", description: "Every account in this run was joined or already a member." });
    setBusy(run.id);
    try {
      await InviteManager.startRun({ link: run.link, onlyIds: ids });
      refreshStatus();
      await qc.invalidateQueries({ queryKey: ["history"] });
      navigate("/");
    } catch (e) {
      toast({ title: "Couldn't start the retry", description: String((e as Error).message).slice(0, 140), variant: "destructive" });
    } finally {
      setBusy(null);
    }
  }

  async function clear() {
    try {
      await InviteManager.clearHistory();
      await qc.invalidateQueries({ queryKey: ["history"] });
      toast({ title: "History cleared" });
    } catch (e) {
      toast({ title: "Couldn't clear the history", description: String((e as Error).message).slice(0, 140), variant: "destructive" });
    }
  }

  return (
    <div>
      <div className="flex items-start justify-between gap-3">
        <div>
          <h1 className="font-display text-xl font-extrabold">History</h1>
          <p className="mt-1 text-sm text-muted-foreground">Every run, saved with its per-account result.</p>
        </div>
        <Button
          size="sm"
          variant="secondary"
          disabled={!runs.length}
          onClick={() => setClearOpen(true)}
          data-testid="button-clear-history"
        >
          <Trash2 className="h-3.5 w-3.5" />
          Clear
        </Button>
      </div>

      <div className="mt-4">
        {query.isLoading ? (
          <div className="space-y-2">
            {[0, 1].map((i) => (
              <Skeleton key={i} className="h-24 w-full rounded-xl" />
            ))}
          </div>
        ) : runs.length === 0 ? (
          <EmptyState
            icon={HistoryIcon}
            title="No runs yet"
            body="Start a run from the Run tab. When it ends, the date, the link and every account result are saved here."
          />
        ) : (
          <ul className="space-y-2.5" data-testid="list-history">
            {runs.map((run) => {
              const isOpen = open.has(run.id);
              const t = totalsOf(run);
              const retryable = t.failed + t.loggedOut + run.results.filter((r) => r.status === "pending").length > 0;
              return (
                <li key={run.id} className="rounded-xl border border-card-border bg-card" data-testid={`card-history-${run.id}`}>
                  <button
                    className="flex w-full items-start justify-between gap-3 p-3.5 text-left"
                    onClick={() => toggle(run.id)}
                    aria-expanded={isOpen}
                    data-testid={`button-expand-${run.id}`}
                  >
                    <div className="min-w-0">
                      <p className="flex items-center gap-1.5 text-xs font-semibold text-muted-foreground">
                        <span className="tabular font-mono">{fmtDate(run.startedAt)}</span>
                        {run.retry && <span className="rounded bg-secondary px-1.5 py-0.5 text-[10px] uppercase tracking-wide">Retry</span>}
                        <span className={cn("rounded px-1.5 py-0.5 text-[10px] uppercase tracking-wide", run.status === "done" ? "bg-emerald-500/15 text-emerald-600 dark:text-emerald-400" : "bg-amber-500/15 text-amber-600 dark:text-amber-400")}>
                          {run.status === "done" ? "Finished" : "Stopped"}
                        </span>
                      </p>
                      <p className="mt-1 truncate font-mono text-xs text-foreground" title={run.link}>
                        {hostOf(run.link)}
                        <span className="text-muted-foreground">{pathOf(run.link)}</span>
                      </p>
                      <p className="mt-0.5 text-xs text-muted-foreground">
                        <span className="tabular font-mono">{run.total}</span> accounts
                        {run.finishedAt ? ` · ${fmtDuration(run.finishedAt - run.startedAt)}` : ""}
                      </p>
                      {totalsLine(run)}
                    </div>
                    <ChevronDown className={cn("mt-0.5 h-4 w-4 shrink-0 text-muted-foreground transition-transform", isOpen && "rotate-180")} />
                  </button>

                  {isOpen && (
                    <div className="border-t border-border/60 px-3.5 pb-3.5">
                      <ul className="divide-y divide-border/60">
                        {run.results.map((r) => (
                          <li key={r.accountId} className="flex items-center justify-between gap-3 py-2" data-testid={`history-row-${r.accountId}`}>
                            <div className="min-w-0">
                              <p className="truncate text-sm font-medium">{r.label}</p>
                              {r.reason && <p className="truncate text-xs text-muted-foreground">{r.reason}</p>}
                            </div>
                            <ResultChip status={r.status} />
                          </li>
                        ))}
                      </ul>
                      <Button
                        size="sm"
                        variant="secondary"
                        className="mt-3"
                        disabled={!retryable || busy === run.id}
                        onClick={() => retry(run)}
                        data-testid={`button-retry-${run.id}`}
                      >
                        <RotateCcw className="h-3.5 w-3.5" />
                        Retry failed only
                      </Button>
                    </div>
                  )}
                </li>
              );
            })}
          </ul>
        )}
      </div>

      <ConfirmDialog
        open={clearOpen}
        onOpenChange={setClearOpen}
        title="Clear history?"
        body="Every saved run and its per-account results are deleted. Saved accounts are not touched."
        confirmLabel="Clear history"
        onConfirm={clear}
      />
    </div>
  );
}
