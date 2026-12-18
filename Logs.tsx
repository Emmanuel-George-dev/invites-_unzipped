import { useCallback, useEffect, useRef, useState } from "react";
import { Link } from "wouter";
import { ArrowLeft, Copy, FileText, RefreshCw, Trash2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { EmptyState } from "@/components/common";
import { useToast } from "@/hooks/use-toast";
import { InviteManager } from "@/lib/native";

/**
 * DEBUG BUILDS ONLY (the route exists only when DEV_TOOLS is true, and the native methods reject in
 * release builds). The step-by-step run log: which page each account opened, which button was
 * pressed and the result with its reason. It refreshes itself every two seconds.
 */
export default function Logs() {
  const { toast } = useToast();
  const [log, setLog] = useState<string | undefined>(undefined);
  const box = useRef<HTMLPreElement | null>(null);
  const warned = useRef(false);

  const load = useCallback(async () => {
    try {
      const r = await InviteManager.getLog();
      setLog(r.log);
    } catch (e) {
      setLog((prev) => prev ?? "");
      // The log refreshes every two seconds: warn once, not on every attempt.
      if (!warned.current) {
        warned.current = true;
        toast({ title: "Log unavailable", description: String((e as Error).message).slice(0, 140), variant: "destructive" });
      }
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    load();
    const t = window.setInterval(load, 2000);
    return () => window.clearInterval(t);
  }, [load]);

  // Keep the newest lines in view.
  useEffect(() => {
    if (box.current) box.current.scrollTop = box.current.scrollHeight;
  }, [log]);

  async function copy() {
    try {
      await navigator.clipboard.writeText(log ?? "");
      toast({ title: "Log copied" });
    } catch {
      toast({ title: "Can't copy", description: "Long-press the text to select it instead.", variant: "destructive" });
    }
  }

  async function clear() {
    try {
      await InviteManager.clearLog();
      setLog("");
    } catch (e) {
      toast({ title: "Couldn't clear the log", description: String((e as Error).message).slice(0, 140), variant: "destructive" });
    }
  }

  return (
    <div>
      <Link href="/settings" className="mb-2 inline-flex items-center gap-1 text-sm font-semibold text-muted-foreground" data-testid="link-back-settings">
        <ArrowLeft className="h-4 w-4" /> Settings
      </Link>
      <div className="flex items-start justify-between gap-3">
        <div>
          <h1 className="font-display text-xl font-extrabold">Run log</h1>
          <p className="mt-1 text-sm text-muted-foreground">What the app did, step by step. Look for RESULT lines to see why an account failed.</p>
        </div>
      </div>

      <div className="mt-3 flex gap-2">
        <Button size="sm" variant="secondary" onClick={load} data-testid="button-refresh-log">
          <RefreshCw className="h-3.5 w-3.5" />
          Refresh
        </Button>
        <Button size="sm" variant="secondary" onClick={copy} disabled={!log} data-testid="button-copy-log">
          <Copy className="h-3.5 w-3.5" />
          Copy
        </Button>
        <Button size="sm" variant="secondary" onClick={clear} disabled={!log} data-testid="button-clear-log">
          <Trash2 className="h-3.5 w-3.5" />
          Clear
        </Button>
      </div>

      <div className="mt-3">
        {log === undefined ? (
          <Skeleton className="h-40 w-full rounded-xl" />
        ) : log === "" ? (
          <EmptyState icon={FileText} title="The log is empty" body="Run an invite in this debug build and the steps appear here." />
        ) : (
          <pre
            ref={box}
            className="max-h-[68vh] overflow-auto whitespace-pre-wrap break-words rounded-xl border border-card-border bg-card p-3 font-mono text-[11px] leading-relaxed text-foreground"
            data-testid="text-run-log"
          >
            {log}
          </pre>
        )}
      </div>
    </div>
  );
}
