/** Shapes shared with the native InviteManager plugin. Keep in sync with the Kotlin side. */

export type AccountHealth = "ok" | "expired";

export interface Account {
  id: string;
  label: string;
  createdAt: number;
  /** 0 when the account has never been used in a run. */
  lastUsedAt: number;
  health: AccountHealth;
  cookieCount: number;
}

/** One account inside one run. "running" is only ever the account being processed right now. */
export type AccountResultStatus = "pending" | "running" | "joined" | "already" | "logged_out" | "failed";

export interface AccountResult {
  accountId: string;
  label: string;
  status: AccountResultStatus;
  /** When the account finished, null while it is pending or running. */
  at: number | null;
  /** Short human note (e.g. "Unknown page", "Session expired"). */
  reason: string | null;
}

export type RunStatus = "idle" | "running" | "stopped" | "done" | "error";

export interface RunTotals {
  joined: number;
  already: number;
  loggedOut: number;
  failed: number;
}

export interface RunSnapshot {
  id: string;
  link: string;
  startedAt: number;
  finishedAt: number | null;
  status: RunStatus;
  total: number;
  processed: number;
  currentAccountId: string | null;
  results: AccountResult[];
  /** Last error that stopped the run, if any. */
  error: string | null;
  delayMin: number;
  delayMax: number;
  /** "Retry failed only" runs are marked so History can show it. */
  retry?: boolean;
  /** New joins the user asked for; 0 or missing = every account. */
  target?: number;
}

export interface NativeStatus {
  state: RunStatus;
  run: RunSnapshot | null;
  /** Number of saved accounts, so the header can show it after a cold start. */
  accountCount: number;
}

export interface AppSettings {
  delayMin: number;
  delayMax: number;
}

/** Debug builds only: what the last processed account really saw. */
export interface DebugPage {
  label: string;
  status: AccountResultStatus;
  url: string;
  text: string;
  at: number;
}

export function totalsOf(run: RunSnapshot | null | undefined): RunTotals {
  const t: RunTotals = { joined: 0, already: 0, loggedOut: 0, failed: 0 };
  if (!run) return t;
  for (const r of run.results) {
    if (r.status === "joined") t.joined++;
    else if (r.status === "already") t.already++;
    else if (r.status === "logged_out") t.loggedOut++;
    else if (r.status === "failed") t.failed++;
  }
  return t;
}

/** Accounts that did not come out as joined/already: the "Retry failed only" set. */
export function failedIds(run: RunSnapshot): string[] {
  return run.results
    .filter((r) => r.status === "failed" || r.status === "logged_out" || r.status === "pending")
    .map((r) => r.accountId);
}
