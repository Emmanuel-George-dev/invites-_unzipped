import { useEffect, useRef, useState } from "react";
import { Link, useLocation } from "wouter";
import { useQueryClient } from "@tanstack/react-query";
import { ChevronRight, CircleCheck, ClipboardPaste, Link2, Minus, Plus, Send, Square, TriangleAlert, Users, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Progress } from "@/components/ui/progress";
import { Skeleton } from "@/components/ui/skeleton";
import { EmptyState, ResultChip, SectionTitle } from "@/components/common";
import { ConfirmDialog } from "@/components/ConfirmDialog";
import { StatusLine } from "@/components/StatusLine";
import { useToast } from "@/hooks/use-toast";
import { refreshStatus, useAccounts, useStatus } from "@/hooks/useInvite";
import { fmtDuration, isValidInviteLink, pct } from "@/lib/format";
import { InviteManager, isNative } from "@/lib/native";
import { totalsOf, type AccountResultStatus, type RunSnapshot } from "@/lib/types";
import { cn } from "@/lib/utils";

const LAST_LINK = "zim-last-link";
const LAST_TARGET = "zim-last-target";
const DISMISSED_RUN = "zim-dismissed-run";

/** "oppsiwon" from https://zealy.io/cw/oppsiwon/invite/... */
function communityOf(link: string): string {
  const m = /\/cw\/([^/?#]+)/.exec(link);
  return m ? m[1] : "invite link";
}

/** "Today, 12:30 PM", "Yesterday, 9:05 AM" or "Dec 9, 4:10 PM". */
function when(ms: number): string {
  const d = new Date(ms);
  const time = d.toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });
  const now = new Date();
  if (d.toDateString() === now.toDateString()) return `Today, ${time}`;
  const yesterday = new Date(now);
  yesterday.setDate(now.getDate() - 1);
  if (d.toDateString() === yesterday.toDateString()) return `Yesterday, ${time}`;
  return `${d.toLocaleDateString(undefined, { month: "short", day: "numeric" })}, ${time}`;
}

function AccountRow({ label, status, reason }: { label: string; status: AccountResultStatus; reason?: string | null }) {
  return (
    <li className="flex items-center justify-between gap-3 px-3.5 py-2.5" data-testid={`row-account-${label}`}>
      <div className="min-w-0">
        <p className="truncate text-sm font-semibold">{label}</p>
        {reason ? <p className="truncate text-xs text-muted-foreground">{reason}</p> : null}
      </div>
      <ResultChip status={status} />
    </li>
  );
}

/** Small colored dots with the four result counts, like the History screen. */
function Counts({ run }: { run: RunSnapshot }) {
  const t = totalsOf(run);
  const parts = [
    { n: t.joined, label: "joined", className: "bg-emerald-500" },
    { n: t.already, label: "already in", className: "bg-sky-500" },
    { n: t.loggedOut, label: "re-login", className: "bg-amber-500" },
    { n: t.failed, label: "failed", className: "bg-destructive" },
  ];
  return (
    <div className="mt-3 flex flex-wrap gap-x-3.5 gap-y-1">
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

/** One compact card for the last finished run. The full details live in History. */
function LastRun({ run, onDismiss }: { run: RunSnapshot; onDismiss: () => void }) {
  const t = totalsOf(run);
  const problem = run.status === "error";
  const stopped = run.status === "stopped";
  const reached = run.target ? t.joined >= run.target : t.joined > 0;
  const tone = problem ? "bad" : stopped || !reached ? "warn" : "ok";
  const Icon = tone === "ok" ? CircleCheck : TriangleAlert;
  const headline = problem ? "Last run hit a problem" : stopped ? "Last run stopped" : "Last run complete";
  const result = run.target ? `${t.joined} of ${run.target} new joins` : `${t.joined} joined`;
  const notes = [
    t.already ? `${t.already} already in` : "",
    t.loggedOut ? `${t.loggedOut} need a re-login` : "",
    t.failed ? `${t.failed} failed` : "",
  ].filter(Boolean);

  return (
    <div className="mt-4 rounded-xl border border-card-border bg-card p-3.5" data-testid="card-last-run">
      <div className="flex items-start gap-3">
        <Icon
          className={cn(
            "mt-0.5 h-5 w-5 shrink-0",
            tone === "ok" && "text-emerald-500",
            tone === "warn" && "text-amber-500",
            tone === "bad" && "text-destructive",
          )}
        />
        <div className="min-w-0 flex-1">
          <p className="text-sm font-semibold">{headline}</p>
          <p className="truncate text-xs text-muted-foreground">
            {communityOf(run.link)} · {when(run.finishedAt ?? run.startedAt)}
          </p>
          <p className="tabular mt-2 font-mono text-sm font-semibold">{result}</p>
          {notes.length ? <p className="mt-0.5 text-xs text-muted-foreground">{notes.join(" · ")}</p> : null}
          {problem && run.error ? <p className="mt-0.5 text-xs text-destructive">{run.error}</p> : null}
        </div>
        <button
          type="button"
          aria-label="Dismiss"
          onClick={onDismiss}
          data-testid="button-dismiss-last-run"
          className="-mr-1 -mt-1 rounded-md p-1.5 text-muted-foreground hover-elevate"
        >
          <X className="h-4 w-4" />
        </button>
      </div>
      <Link
        href="/history"
        className="mt-3 flex items-center justify-between border-t border-border/60 pt-2.5 text-xs font-semibold text-primary"
        data-testid="link-last-run-history"
      >
        View details in History
        <ChevronRight className="h-4 w-4" />
      </Link>
    </div>
  );
}

export default function Run() {
  const [, navigate] = useLocation();
  const { toast } = useToast();
  const qc = useQueryClient();
  const status = useStatus();
  const accountsQuery = useAccounts();
  const accounts = accountsQuery.data?.accounts ?? [];
  const run = status.run;
  const running = status.state === "running";

  const [link, setLink] = useState(() => localStorage.getItem(LAST_LINK) ?? "");
  const [wanted, setWanted] = useState(() => localStorage.getItem(LAST_TARGET) || "1");
  const [dismissedRun, setDismissedRun] = useState(() => localStorage.getItem(DISMISSED_RUN) ?? "");
  const [busy, setBusy] = useState(false);
  // Accounts already in the community of the pasted link (remembered from earlier runs).
  const [usedIds, setUsedIds] = useState<string[]>([]);
  const [confirmReset, setConfirmReset] = useState(false);

  // Remember the last invite link, but only once it looks usable.
  useEffect(() => {
    if (isValidInviteLink(link)) localStorage.setItem(LAST_LINK, link.trim());
  }, [link]);

  useEffect(() => {
    localStorage.setItem(LAST_TARGET, wanted);
  }, [wanted]);

  // One short message when a run ends while this screen is open.
  const previousState = useRef(status.state);
  useEffect(() => {
    if (previousState.current === "running" && status.state !== "running" && run) {
      const t = totalsOf(run);
      toast({
        title: run.status === "stopped" ? "Run stopped" : "Run finished",
        description: run.target ? `${t.joined} of ${run.target} new joins` : `${t.joined} joined`,
      });
    }
    previousState.current = status.state;
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [status.state]);

  const valid = isValidInviteLink(link);
  const slug = valid ? (/\/cw\/([^/?#]+)/.exec(link)?.[1]?.toLowerCase() ?? null) : null;

  // Look up who is already in this community whenever the link's community or the run progress changes.
  const ledgerKey = `${status.state}:${run?.processed ?? 0}`;
  useEffect(() => {
    if (!isNative || !slug) {
      setUsedIds([]);
      return;
    }
    let alive = true;
    InviteManager.getLedger({ link: link.trim() })
      .then((r) => {
        if (alive) setUsedIds(r.usedIds);
      })
      .catch(() => {
        if (alive) setUsedIds([]);
      });
    return () => {
      alive = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [slug, ledgerKey]);

  const usedSet = new Set(usedIds);
  const usedCount = slug ? accounts.filter((a) => usedSet.has(a.id)).length : 0;
  const available = accounts.length - usedCount;
  // 1 up to the accounts still available for this community (never above 100). 0 only while the box is empty.
  const maxPick = Math.min(100, Math.max(available, 1));
  const parsed = parseInt(wanted, 10);
  const target = Number.isFinite(parsed) ? Math.min(maxPick, Math.max(1, parsed)) : 0;
  const bump = (d: number) => setWanted(String(Math.min(maxPick, Math.max(1, (target || 1) + d))));
  // If accounts were removed, pull a too-high number down to what is available.
  useEffect(() => {
    if (Number.isFinite(parsed) && parsed > maxPick) setWanted(String(maxPick));
  }, [parsed, maxPick]);
  const totals = totalsOf(run);
  // Expired sessions are skipped by runs until the account is logged in again.
  const expired = accounts.filter((a) => a.health !== "ok").length;
  const showLastRun = !running && !!run && run.id !== dismissedRun;
  const currentLabel = run?.results.find((r) => r.accountId === run.currentAccountId)?.label;

  function dismissLastRun() {
    if (!run) return;
    localStorage.setItem(DISMISSED_RUN, run.id);
    setDismissedRun(run.id);
  }

  async function paste() {
    try {
      const text = await navigator.clipboard.readText();
      if (!text.trim()) return toast({ title: "Clipboard is empty" });
      setLink(text.trim());
    } catch {
      toast({ title: "Can't read the clipboard", description: "Long-press the field and paste the link instead.", variant: "destructive" });
    }
  }

  async function start() {
    if (!isNative) return toast({ title: "Open the Android app to run", variant: "destructive" });
    if (!valid) return toast({ title: "That is not an http(s) link", variant: "destructive" });
    if (!accounts.length) return toast({ title: "Add an account first", variant: "destructive" });
    setBusy(true);
    try {
      await InviteManager.startRun({ link: link.trim(), target });
      refreshStatus();
      qc.invalidateQueries({ queryKey: ["history"] });
    } catch (e) {
      toast({ title: "Couldn't start the run", description: String((e as Error).message).slice(0, 140), variant: "destructive" });
    } finally {
      setBusy(false);
    }
  }

  async function stop() {
    setBusy(true);
    try {
      await InviteManager.stopRun();
      refreshStatus();
      qc.invalidateQueries({ queryKey: ["history"] });
    } catch (e) {
      toast({ title: "Couldn't stop the run", description: String((e as Error).message).slice(0, 140), variant: "destructive" });
    } finally {
      setBusy(false);
    }
  }

  if (accountsQuery.isLoading) {
    return (
      <div className="space-y-3">
        <Skeleton className="h-16 w-full rounded-xl" />
        <Skeleton className="h-28 w-full rounded-xl" />
        <Skeleton className="h-12 w-full rounded-xl" />
      </div>
    );
  }

  if (!accounts.length && !run) {
    return (
      <div>
        <StatusLine />
        <EmptyState
          icon={Users}
          title="No accounts yet"
          body="Add each Zealy account once. Its session is kept encrypted on this phone, so a run can accept the same invite with all of them."
        >
          <Button onClick={() => navigate("/accounts")} data-testid="button-add-first-account">
            Add an account
          </Button>
        </EmptyState>
      </div>
    );
  }

  return (
    <div>
      {/* Heading */}
      <div className="mb-4">
        <h1 className="font-display text-xl font-extrabold" data-testid="text-run-heading">
          {running ? "Run in progress" : "New invite run"}
        </h1>
        <p className="mt-0.5 text-sm text-muted-foreground" data-testid="text-run-subtitle">
          {running
            ? "It keeps running if you leave the app."
            : `${accounts.length} account${accounts.length === 1 ? "" : "s"} ready${expired > 0 ? ` · ${expired} need a re-login` : ""}`}
        </p>
      </div>

      {running && run ? (
        <>
          {/* Live progress */}
          <div className="rounded-xl border border-card-border bg-card p-3.5" data-testid="card-progress">
            <div className="flex items-baseline justify-between gap-3">
              <p className="truncate text-[11px] font-semibold uppercase tracking-wider text-muted-foreground">{communityOf(run.link)}</p>
              <p className="tabular shrink-0 font-mono text-xs text-muted-foreground">
                ≈ {fmtDuration((run.total - run.processed) * ((run.delayMin + run.delayMax) / 2) * 1000)} left
              </p>
            </div>
            <p className="tabular mt-1.5 font-display text-3xl font-extrabold" data-testid="text-progress-main">
              {run.target ? totals.joined : run.processed}
              <span className="text-base font-semibold text-muted-foreground">
                {run.target ? ` / ${run.target} new joins` : ` / ${run.total} processed`}
              </span>
            </p>
            <Progress
              value={run.target ? pct(totals.joined, run.target) : pct(run.processed, run.total)}
              className="mt-2.5 h-2"
              data-testid="progress-run"
            />
            <Counts run={run} />
            <p className="mt-2.5 text-xs text-muted-foreground">
              {currentLabel ? `Working on ${currentLabel} · ` : ""}
              {run.processed} account{run.processed === 1 ? "" : "s"} tried · {run.delayMin}-{run.delayMax} s between accounts
            </p>
          </div>

          <Button
            size="lg"
            variant="destructive"
            className="mt-3 w-full py-3 text-base font-bold"
            disabled={busy}
            onClick={stop}
            data-testid="button-stop-run"
          >
            <Square className="h-4 w-4" /> Stop
          </Button>

          <SectionTitle
            action={<span className="tabular font-mono text-xs text-muted-foreground">{run.processed}/{run.total}</span>}
          >
            Accounts
          </SectionTitle>
          <ul className="divide-y divide-border/60 rounded-xl border border-card-border bg-card" data-testid="list-run-accounts">
            {run.results.map((r) => (
              <AccountRow key={r.accountId} label={r.label} status={r.status} reason={r.reason} />
            ))}
          </ul>
        </>
      ) : (
        <>
          {/* Setup: link + how many */}
          <div className="rounded-xl border border-card-border bg-card p-3.5">
            <label htmlFor="invite-link" className="text-[11px] font-semibold uppercase tracking-wider text-muted-foreground">
              Invite link
            </label>
            <div className="relative mt-1.5">
              <Link2 className="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground" />
              <Input
                id="invite-link"
                value={link}
                onChange={(e) => setLink(e.target.value)}
                placeholder="https://zealy.io/cw/…/invite/…"
                autoCapitalize="none"
                autoCorrect="off"
                spellCheck={false}
                inputMode="url"
                data-testid="input-invite-link"
                className="h-10 pl-8 pr-[5.25rem] font-mono text-xs"
              />
              {/* Wrapper does the positioning: .hover-elevate sets position: relative on the button itself. */}
              <div className="absolute right-1 top-1/2 -translate-y-1/2">
                <Button type="button" size="sm" variant="secondary" onClick={paste} data-testid="button-paste">
                  <ClipboardPaste className="h-3.5 w-3.5" />
                  Paste
                </Button>
              </div>
            </div>
            {link && !valid ? (
              <p className="mt-1.5 text-xs text-destructive">Paste a full link that starts with http:// or https://.</p>
            ) : null}

            {/* How many accounts are already in this community (skipped by the next run) */}
            {slug && accounts.length > 0 ? (
              <div className="mt-3" data-testid="block-community-usage">
                <div className="flex items-baseline justify-between gap-3">
                  <p className="truncate text-xs font-semibold">{slug}</p>
                  <p className="tabular shrink-0 font-mono text-xs" data-testid="text-community-used">
                    <span className="font-semibold">{usedCount}</span> / {accounts.length} already in
                  </p>
                </div>
                <Progress value={pct(usedCount, accounts.length)} className="mt-1.5 h-1.5" data-testid="progress-community" />
                <div className="mt-1.5 flex items-center justify-between gap-3">
                  <p className="text-xs text-muted-foreground">
                    {available > 0 ? `${available} available. Accounts already in are skipped.` : "All your accounts are already in this community."}
                  </p>
                  {usedCount > 0 ? (
                    <button
                      type="button"
                      onClick={() => setConfirmReset(true)}
                      className="shrink-0 text-xs font-semibold text-primary"
                      data-testid="button-reset-community"
                    >
                      Reset
                    </button>
                  ) : null}
                </div>
              </div>
            ) : null}

            <div className="my-3.5 border-t border-border/60" />

            <div className="flex items-center justify-between gap-3">
              <div className="min-w-0">
                <label htmlFor="invite-count" className="text-sm font-semibold">
                  New invites
                </label>
                <p className="text-xs text-muted-foreground">
                  1 to {maxPick} · {slug ? `${available} available` : `${accounts.length} saved`}
                </p>
              </div>
              <div className="flex shrink-0 items-center gap-2">
                <Button size="icon" variant="secondary" onClick={() => bump(-1)} disabled={target <= 1} aria-label="Fewer" data-testid="button-count-minus">
                  <Minus className="h-4 w-4" />
                </Button>
                <Input
                  id="invite-count"
                  value={wanted}
                  onChange={(e) => {
                    // Digits only, no leading zero, never above what is available.
                    const digits = e.target.value.replace(/\D/g, "").replace(/^0+/, "").slice(0, 3);
                    setWanted(digits === "" ? "" : String(Math.min(maxPick, parseInt(digits, 10))));
                  }}
                  onBlur={() => setWanted(String(target || 1))}
                  inputMode="numeric"
                  data-testid="input-invite-count"
                  className="h-10 w-16 text-center font-mono text-sm"
                />
                <Button size="icon" variant="secondary" onClick={() => bump(1)} disabled={target >= maxPick} aria-label="More" data-testid="button-count-plus">
                  <Plus className="h-4 w-4" />
                </Button>
              </div>
            </div>
            <p className="mt-2.5 text-xs text-muted-foreground">
              An account that was already in, needs a re-login or fails doesn't count. The next account takes its place until this many have newly joined.
            </p>
          </div>

          {/* The one big action */}
          <Button
            size="lg"
            className="mt-3 w-full py-3 text-base font-bold"
            disabled={busy || !valid || !accounts.length || target < 1 || (!!slug && available < 1)}
            onClick={start}
            data-testid="button-start-run"
          >
            <Send className="h-4 w-4" />
            {`Get ${Math.max(target, 1)} new invite${target <= 1 ? "" : "s"}`}
          </Button>

          {expired > 0 && (
            <p className="mt-2 text-xs text-amber-600 dark:text-amber-400" data-testid="text-expired-note">
              {expired} account{expired === 1 ? "" : "s"} need{expired === 1 ? "s" : ""} to log in again and will be skipped.{" "}
              <Link href="/accounts" className="font-semibold underline underline-offset-2">
                Fix {expired === 1 ? "it" : "them"}
              </Link>
            </p>
          )}

          {showLastRun && run ? <LastRun run={run} onDismiss={dismissLastRun} /> : null}
        </>
      )}

      <ConfirmDialog
        open={confirmReset}
        onOpenChange={setConfirmReset}
        title={slug ? `Forget ${slug}?` : "Forget this community?"}
        body="The app will no longer remember which accounts are already in it, so the next run tries all of them again. Use this if an account left the community or was remembered by mistake."
        confirmLabel="Reset"
        onConfirm={async () => {
          try {
            await InviteManager.clearLedger({ link: link.trim() });
            setUsedIds([]);
          } catch (e) {
            toast({ title: "Couldn't reset", description: String((e as Error).message).slice(0, 140), variant: "destructive" });
          }
        }}
      />
    </div>
  );
}
