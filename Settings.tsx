import { useEffect, useState } from "react";
import { Link } from "wouter";
import { useQueryClient } from "@tanstack/react-query";
import { Bug, FileText, Moon, ShieldCheck, Trash2, Timer } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Switch } from "@/components/ui/switch";
import { Field, SectionTitle } from "@/components/common";
import { ConfirmDialog } from "@/components/ConfirmDialog";
import { useToast } from "@/hooks/use-toast";
import { useAccounts, useSettings } from "@/hooks/useInvite";
import { useTheme } from "@/hooks/useTheme";
import { DEV_TOOLS } from "@/lib/devtools";
import { InviteManager, isNative } from "@/lib/native";

export default function Settings() {
  const { toast } = useToast();
  const qc = useQueryClient();
  const settings = useSettings();
  const accounts = useAccounts().data?.accounts ?? [];
  const { theme, setTheme } = useTheme();

  const [min, setMin] = useState("3");
  const [max, setMax] = useState("8");
  const [saving, setSaving] = useState(false);
  const [removeAllOpen, setRemoveAllOpen] = useState(false);

  useEffect(() => {
    if (settings.data) {
      setMin(String(settings.data.delayMin));
      setMax(String(settings.data.delayMax));
    }
  }, [settings.data]);

  async function saveDelay() {
    const a = Math.round(Number(min));
    const b = Math.round(Number(max));
    if (!Number.isFinite(a) || !Number.isFinite(b) || a < 0 || b < 0 || a > 120 || b > 120) {
      return toast({ title: "Use 0 to 120 seconds", variant: "destructive" });
    }
    if (a > b) return toast({ title: "The minimum must not be larger than the maximum", variant: "destructive" });
    setSaving(true);
    try {
      const next = await InviteManager.setSettings({ delayMin: a, delayMax: b });
      setMin(String(next.delayMin));
      setMax(String(next.delayMax));
      await qc.invalidateQueries({ queryKey: ["settings"] });
      toast({ title: "Delay saved", description: `${next.delayMin}-${next.delayMax} seconds between accounts.` });
    } catch (e) {
      toast({ title: "Couldn't save the delay", description: String((e as Error).message).slice(0, 140), variant: "destructive" });
    } finally {
      setSaving(false);
    }
  }

  async function removeAll() {
    try {
      await InviteManager.removeAllAccounts();
      await qc.invalidateQueries({ queryKey: ["accounts"] });
      toast({ title: "All accounts removed" });
    } catch (e) {
      toast({ title: "Couldn't remove the accounts", description: String((e as Error).message).slice(0, 140), variant: "destructive" });
    }
  }

  return (
    <div>
      <h1 className="font-display text-xl font-extrabold">Settings</h1>
      <p className="mt-1 text-sm text-muted-foreground">Run timing, appearance and the accounts on this phone.</p>

      <SectionTitle>Run timing</SectionTitle>
      <div className="rounded-xl border border-card-border bg-card p-3.5">
        <p className="flex items-center gap-2 text-sm font-semibold">
          <Timer className="h-4 w-4 text-primary" />
          Delay between accounts
        </p>
        <p className="mt-1 text-xs text-muted-foreground">
          After each account the run waits a random time in this range. Accounts are always processed one at a time.
        </p>
        <div className="mt-3 grid grid-cols-2 gap-2">
          <Field label="Minimum (s)">
            <Input
              value={min}
              onChange={(e) => setMin(e.target.value.replace(/[^0-9]/g, ""))}
              inputMode="numeric"
              className="tabular font-mono"
              data-testid="input-delay-min"
            />
          </Field>
          <Field label="Maximum (s)">
            <Input
              value={max}
              onChange={(e) => setMax(e.target.value.replace(/[^0-9]/g, ""))}
              inputMode="numeric"
              className="tabular font-mono"
              data-testid="input-delay-max"
            />
          </Field>
        </div>
        <Button className="mt-3" size="sm" onClick={saveDelay} disabled={saving} data-testid="button-save-delay">
          Save delay
        </Button>
      </div>

      <SectionTitle>Appearance</SectionTitle>
      <div className="flex items-center justify-between gap-3 rounded-xl border border-card-border bg-card p-3.5">
        <div className="flex items-center gap-3">
          <Moon className="h-4 w-4 text-primary" />
          <div>
            <p className="text-sm font-semibold">Dark mode</p>
            <p className="text-xs text-muted-foreground">Same palette as QuestPilot, with the magenta accent.</p>
          </div>
        </div>
        <Switch
          checked={theme === "dark"}
          onCheckedChange={(v) => setTheme(v ? "dark" : "light")}
          aria-label="Toggle dark mode"
          data-testid="switch-dark-mode"
        />
      </div>

      <SectionTitle>Accounts</SectionTitle>
      <div className="rounded-xl border border-card-border bg-card p-3.5">
        <div className="flex items-center justify-between gap-3">
          <div>
            <p className="text-sm font-semibold">Remove all accounts</p>
            <p className="text-xs text-muted-foreground">
              {accounts.length ? `${accounts.length} saved session${accounts.length === 1 ? "" : "s"} will be deleted.` : "No accounts are saved."}
            </p>
          </div>
          <Button
            size="sm"
            variant="destructive"
            disabled={!accounts.length}
            onClick={() => setRemoveAllOpen(true)}
            data-testid="button-remove-all"
          >
            <Trash2 className="h-3.5 w-3.5" />
            Remove
          </Button>
        </div>
      </div>

      <SectionTitle>About</SectionTitle>
      <div className="space-y-2 rounded-xl border border-card-border bg-card p-3.5 text-sm">
        <p className="flex items-center gap-2 font-semibold">
          <ShieldCheck className="h-4 w-4 text-primary" />
          Sessions stay on this phone
        </p>
        <p className="text-xs text-muted-foreground">
          Each account is only its Zealy session cookies, encrypted with a key from the Android Keystore. No password and no server:
          the run happens entirely on the device, in a foreground service, so it keeps going with the screen off.
        </p>
        <p className="text-xs text-muted-foreground">
          Result detection reads the page after the Join / Accept button is pressed. Zealy changes its pages from time to time; the
          matching rules live in one small native file (InviteRules.kt) so they are easy to adjust.
        </p>
        <p className="text-xs text-muted-foreground">Version 1.0.0 · plain sequential runs, no fingerprint changes.</p>
      </div>

      {DEV_TOOLS && (
        <>
          <SectionTitle>Debug</SectionTitle>
          <Link href="/debug" className="flex items-center gap-3 rounded-xl border border-card-border bg-card p-3.5 hover-elevate" data-testid="link-debug">
            <Bug className="h-5 w-5 text-primary" />
            <div className="min-w-0 flex-1">
              <p className="text-sm font-semibold">Last page</p>
              <p className="text-xs text-muted-foreground">Final URL and page text for the last processed account</p>
            </div>
          </Link>
          <Link href="/logs" className="mt-2 flex items-center gap-3 rounded-xl border border-card-border bg-card p-3.5 hover-elevate" data-testid="link-logs">
            <FileText className="h-5 w-5 text-primary" />
            <div className="min-w-0 flex-1">
              <p className="text-sm font-semibold">Run log</p>
              <p className="text-xs text-muted-foreground">Every step of a run: pages opened, buttons pressed, errors and why an account failed</p>
            </div>
          </Link>
        </>
      )}

      <ConfirmDialog
        open={removeAllOpen}
        onOpenChange={setRemoveAllOpen}
        title="Remove all accounts?"
        body="Every saved session is deleted from this phone. This cannot be undone."
        confirmLabel="Remove all"
        onConfirm={removeAll}
      />
    </div>
  );
}
