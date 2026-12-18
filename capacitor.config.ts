import type { CapacitorConfig } from "@capacitor/cli";

const config: CapacitorConfig = {
  appId: "io.zealyinvites.app",
  appName: "Zealy Invite Manager",
  webDir: "dist",
  android: {
    // Everything that talks to zealy.io happens in the native plugin, never in this WebView.
    allowMixedContent: false,
  },
};

export default config;
