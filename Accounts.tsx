import { useState } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { LogIn, Plus, Trash2, Users } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { EmptyState, SectionTitle } from "@/components/common";
import { ConfirmDialog } from "@/components/ConfirmDialog";
import { useToast } from "@/hooks/use-toast";
import { refreshStatus, useAccounts } from "@/hooks/useInvite";
import { DEV_TOOLS } from "@/lib/devtools";
import { fmtDate, isValidInviteLink } from "@/lib/format";
import { InviteManager, isNative } from "@/lib/native";
import type { Account } from "@/lib/types";
import { cn } from "@/lib/utils";

export default function Accounts() {
  const { toast } = useToast();
  const qc = useQueryClient();
  const query = useAccounts();
  const accounts = query.data?.accounts ?? [];
  const max = query.data?.max ?? 100;
  const [adding, setAdding] = useState(false);
  const [toRemove, setToRemove] = useState<Account | null>(null);

  const full = accounts.length >= max;

  async function add() {
    if (!isNative) return toast({ title: "Open the Android app to add an account", variant: "destructive" });
    setAdding(true);
    try {
      const r = await InviteManager.startAddAccount();
      if (r.added) toast({ title: "Account added", description: r.account?.label });
      await qc.invalidateQueries({ queryKey: ["accounts"] });
      refreshStatus();
    } catch (e) {
      toast({ title: "Couldn't add the account", description: String((e as Error).message).slice(0, 140), variant: "destructive" });
    } finally {
      setAdding(false);
    }
  }

  /** Expired session: log in again and keep the same account (label and history stay). */
  async function relogin(a: Account) {
    if (!isNative) return toast({ title: "Open the Android app to log in", variant: "destructive" });
    setAdding(true);
    try {
      const r = await InviteManager.startAddAccount({ accountId: a.id });
      if (r.added) toast({ title: "Logged in again", description: a.label });
      await qc.invalidateQueries({ queryKey: ["accounts"] });
      refreshStatus();
    } catch (e) {
      toast({ title: "Couldn't log in again", description: String((e as Error).message).slice(0, 140), variant: "destructive" });
    } finally {
      setAdding(false);
    }
  }

  /** Debug builds: join with this account by hand while every request is written to the Run log. */
  async function byHand(a: Account) {
    const link = (localStorage.getItem("zim-last-link") ?? "").trim();
    if (!isValidInviteLink(link)) {
      return toast({ title: "Paste an invite link on the Run tab first", variant: "destructive" });
    }
    try {
      await InviteManager.openByHand({ accountId: a.id, link });
    } catch (e) {
      toast({ title: "Couldn't open it", description: String((e as Error).message).slice(0, 140), variant: "destructive" });
    }
  }

  async function remove(a: Account) {
    try {
      await InviteManager.removeAccount({ id: a.id });
      await qc.invalidateQueries({ queryKey: ["accounts"] });
      refreshStatus();
      toast({ title: `Removed ${a.label}` });
    } catch (e) {
      toast({ title: "Couldn't remove the account", description: String((e as Error).message).slice(0, 140), variant: "destructive" });
    }
  }

  return (
    <div>
      <div className="flex items-end justify-between gap-3">
        <div>
          <h1 className="font-display text-xl font-extrabold">Accounts</h1>
          <p className="mt-1 text-sm text-muted-foreground">Each account is one Zealy session, kept encrypted on this phone.</p>
        </div>
      </div>

      <div className="mt-3 flex items-center justify-between gap-3 rounded-xl border border-card-border bg-card p-3.5">
        <div>
          <p className="text-[11px] font-semibold uppercase tracking-wider text-muted-foreground">Saved accounts</p>
          <p className="tabular mt-0.5 font-mono text-lg font-bold" data-testid="text-account-count">
            {accounts.length} / {max}
          </p>
        </div>
        <Button onClick={add} disabled={adding || full} data-testid="button-add-account">
          <Plus className="h-4 w-4" />
          Add account
        </Button>
      </div>
      {full && (
        <p className="mt-1.5 text-xs text-muted-foreground">
          The limit is {max} accounts. Remove one to add another.
        </p>
      )}

      <SectionTitle>Saved</SectionTitle>
      {query.isLoading ? (
        <div className="space-y-2">
          {[0, 1, 2].map((i) => (
            <Skeleton key={i} className="h-16 w-full rounded-xl" />
          ))}
        </div>
      ) : accounts.length === 0 ? (
        <EmptyState
          icon={Users}
          title="No accounts yet"
          body="Tap Add account, log in to Zealy in the window that opens, then tap Save and give it a label."
        >
          <Button onClick={add} disabled={adding} data-testid="button-add-first">
            <Plus className="h-4 w-4" />
            Add account
          </Button>
        </EmptyState>
      ) : (
        <ul className="divide-y divide-border/60 rounded-xl border border-card-border bg-card" data-testid="list-accounts">
          {accounts.map((a) => (
            <li key={a.id} className="flex items-center justify-between gap-3 px-3.5 py-3" data-testid={`row-account-${a.id}`}>
              <div className="min-w-0">
                <p className="truncate text-sm font-semibold">{a.label}</p>
                <p className="flex items-center gap-1.5 text-xs">
                  <span
                    className={cn(
                      "inline-flex items-center gap-1 font-semibold",
                      a.health === "ok" ? "text-emerald-600 dark:text-emerald-400" : "text-amber-600 dark:text-amber-400",
                    )}
                  >
                    <span className={cn("h-1.5 w-1.5 rounded-full", a.health === "ok" ? "bg-emerald-500" : "bg-amber-500")} />
                    {a.health === "ok" ? "Session OK" : "Expired"}
                  </span>
                  <span className="text-muted-foreground">· {a.lastUsedAt ? `used ${fmtDate(a.lastUsedAt)}` : "never used"}</span>
                </p>
              </div>
              <div className="flex shrink-0 items-center gap-1">
                {DEV_TOOLS && a.health === "ok" && (
                  <Button size="sm" variant="secondary" onClick={() => byHand(a)} data-testid={`button-byhand-${a.id}`}>
                    By hand
                  </Button>
                )}
                {a.health !== "ok" && (
                  <Button size="sm" onClick={() => relogin(a)} disabled={adding} data-testid={`button-relogin-${a.id}`}>
                    <LogIn className="h-3.5 w-3.5" />
                    Log in again
                  </Button>
                )}
                <Button
                  size="icon"
                  variant="ghost"
                  aria-label={`Remove ${a.label}`}
                  data-testid={`button-remove-${a.id}`}
                  onClick={() => setToRemove(a)}
                  className="text-muted-foreground"
                >
                  <Trash2 className="h-4 w-4" />
                </Button>
              </div>
            </li>
          ))}
        </ul>
      )}

      <ConfirmDialog
        open={!!toRemove}
        onOpenChange={(v) => !v && setToRemove(null)}
        title={toRemove ? `Remove ${toRemove.label}?` : "Remove account?"}
        body="Its saved session is deleted from this phone. You can add the account again at any time."
        confirmLabel="Remove"
        onConfirm={async () => {
          if (toRemove) await remove(toRemove);
          setToRemove(null);
        }}
      />
    </div>
  );
}
