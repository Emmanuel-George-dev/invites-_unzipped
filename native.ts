import { Capacitor, registerPlugin, type PluginListenerHandle } from "@capacitor/core";
import type { Account, AppSettings, DebugPage, NativeStatus, RunSnapshot } from "@/lib/types";

/**
 * Bridge to the Kotlin "InviteManager" plugin (android/app/src/main/java/io/zealyinvites/app).
 * Every Zealy request happens natively; the WebView of the UI never touches zealy.io.
 */
export interface InviteManagerPlugin {
  /** Opens the native login screen. Resolves added:false when the user backs out. */
/** Pass accountId to log an existing (expired) account in again instead of adding a new one. */
  startAddAccount(o?: { accountId?: string }): Promise<{ added: boolean; account?: Account }>;
  listAccounts(): Promise<{ accounts: Account[]; max: number }>;
  removeAccount(o: { id: string }): Promise<void>;
  removeAllAccounts(): Promise<void>;
  /** onlyIds = "Retry failed only". */
  /** target = stop after this many NEW joins (accounts that were already in do not count). */
  startRun(o: { link: string; onlyIds?: string[]; target?: number }): Promise<{ runId: string }>;
  stopRun(): Promise<void>;
  getStatus(): Promise<NativeStatus>;
  getHistory(): Promise<{ runs: RunSnapshot[] }>;
  clearHistory(): Promise<void>;
  getSettings(): Promise<AppSettings>;
  setSettings(o: Partial<AppSettings>): Promise<AppSettings>;
  /** Debug builds only; rejects in release builds. */
  getDebug(): Promise<{ page: DebugPage | null }>;
  /** Saved accounts already in the community of this invite link (remembered from earlier runs). */
  getLedger(o: { link: string }): Promise<{ community: string | null; usedIds: string[] }>;
  /** Forget which accounts are in the community of this invite link. */
  clearLedger(o: { link: string }): Promise<void>;
  /** Debug builds only: the step-by-step run log; rejects in release builds. */
  getLog(): Promise<{ log: string }>;
  clearLog(): Promise<void>;
  /** Debug builds only: open the invite for one account in a visible browser to join by hand. */
  openByHand(o: { accountId: string; link: string }): Promise<void>;
  addListener(event: "runProgress", fn: (e: NativeStatus) => void): Promise<PluginListenerHandle>;
  addListener(event: "accountsChanged", fn: () => void): Promise<PluginListenerHandle>;
}

export const isNative = Capacitor.isNativePlatform();
export const InviteManager = registerPlugin<InviteManagerPlugin>("InviteManager");
