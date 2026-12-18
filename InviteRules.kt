package io.zealyinvites.app

import org.json.JSONArray

/**
 * ALL result matching lives here. Zealy changes its invite page from time to time: when the
 * results start coming back as "Unknown page", adjust the lists below and rebuild. Nothing else
 * in the app knows about page text.
 *
 * The same file also builds the small script that finds and presses the Join / Accept button,
 * so the button labels and the result phrases sit together.
 */
object InviteRules {
    /** How long one account may take, and how often the page is inspected. */
    const val TIMEOUT_MS = 30_000L
    const val POLL_MS = 900L
    /** Text kept for the (debug only) last-page view. */
    const val MAX_TEXT = 4000

    /**
     * Button labels that mean "accept this invite". Compared lowercased and trimmed, exact match,
     * so "Join 12 quests" in the nav does not match.
     */
    private val BUTTON_WORDS = listOf(
        "join",
        "join now",
        "join community",
        "join the community",
        "join zealy",
        "accept",
        "accept invite",
        "accept invitation",
        "accept & join",
        "claim invite",
        "continue",
    )

    /** A page under these paths means the saved session is not logged in any more. */
    private val LOGIN_PATH = Regex("/(login|log-in|sign-in|signin|auth|register)(/|$)", RegexOption.IGNORE_CASE)

    private val LOGGED_OUT = listOf(
        "log in to continue",
        "sign in to continue",
        "you need to log in",
        "you must be logged in",
        "please log in to",
        "log in to zealy",
        "your session has expired",
        "session expired",
    )

    private val ALREADY = listOf(
        "already a member",
        "already joined",
        "already part of",
        "already accepted",
        "you are already",
        "you're already",
        "you have already joined",
        "invitation already accepted",
    )

    private val FAILED = listOf(
        "invite is invalid",
        "invalid invite",
        "invite has expired",
        "invite expired",
        "expired invite",
        "invite not found",
        "invite link is not valid",
        "something went wrong",
        "couldn't accept the invite",
        "could not accept the invite",
    )

    data class Verdict(val status: String, val reason: String?)

    /**
     * null = the page does not say anything conclusive yet (keep polling).
     * status is one of "joined", "already", "logged_out", "failed".
     */
    fun classify(url: String, pageText: String): Verdict? {
        val text = pageText.lowercase().replace(Regex("\\s+"), " ")

        // 1. Not logged in: Zealy sent us to its login page, or the page asks for a login.
        val path = try {
            android.net.Uri.parse(url).path ?: ""
        } catch (_: Exception) {
            ""
        }
        if (LOGIN_PATH.containsMatchIn(path)) return Verdict("logged_out", "Session expired")
        if (LOGGED_OUT.any { text.contains(it) }) return Verdict("logged_out", "Session expired")

        // 2. Already in the community.
        ALREADY.firstOrNull { text.contains(it) }?.let { return Verdict("already", null) }

        // 3. "Joined" is never decided from page text (a phrase like "you're in" can appear on any
        //    page). The engine confirms a join from Zealy's own answer to the request the page sends.

        // 4. Zealy says the invite itself is the problem.
        FAILED.firstOrNull { text.contains(it) }?.let { return Verdict("failed", "Invite rejected") }

        return null
    }

    /**
     * Records the requests the page sends and what Zealy answers, so a join is confirmed by the
     * server's reply and not guessed from the page. For join-related calls only, the request body
     * and the answer are kept too (shortened, long tokens masked) so the log shows what was sent.
     */
    private fun hookJs(): String = """
        if (!window.__zimNet) {
          window.__zimNet = [];
          var JOINISH = /(join|member|invit|referr)/i;
          var zimMask = function (t) {
            return String(t == null ? '' : t).replace(/[A-Za-z0-9_.\-]{40,}/g, '[long]').slice(0, 240);
          };
          var zimRec = function (m, u, s, x) {
            if (window.__zimNet.length < 80) {
              window.__zimNet.push({ m: m, u: String(u).split('?')[0].slice(0, 140), s: s, t: Date.now(), x: x || '' });
            }
          };
          var origFetch = window.fetch;
          if (origFetch) {
            window.fetch = function (input, init) {
              var u = (typeof input === 'string') ? input : ((input && input.url) || '');
              var m = String((init && init.method) || (input && input.method) || 'GET').toUpperCase();
              var body = (init && typeof init.body === 'string') ? init.body : '';
              return origFetch.apply(this, arguments).then(
                function (r) {
                  if (JOINISH.test(String(u))) {
                    var status = r.status;
                    try {
                      r.clone().text().then(
                        function (txt) { zimRec(m, u, status, 'body=' + zimMask(body) + ' resp=' + zimMask(txt)); },
                        function () { zimRec(m, u, status, 'body=' + zimMask(body)); }
                      );
                    } catch (e) { zimRec(m, u, status, ''); }
                  } else {
                    zimRec(m, u, r.status);
                  }
                  return r;
                },
                function (e) { zimRec(m, u, 0); throw e; }
              );
            };
          }
          var xOpen = XMLHttpRequest.prototype.open;
          var xSend = XMLHttpRequest.prototype.send;
          XMLHttpRequest.prototype.open = function (m, u) {
            this.__zm = [String(m || 'GET').toUpperCase(), String(u || '')];
            return xOpen.apply(this, arguments);
          };
          XMLHttpRequest.prototype.send = function (b) {
            var x = this;
            x.__zb = (typeof b === 'string') ? b : '';
            x.addEventListener('loadend', function () {
              if (!x.__zm) return;
              var extra = '';
              if (JOINISH.test(x.__zm[1])) {
                var resp = '';
                try { resp = (x.responseType === '' || x.responseType === 'text') ? x.responseText : ''; } catch (e) {}
                extra = 'body=' + zimMask(x.__zb) + ' resp=' + zimMask(resp);
              }
              zimRec(x.__zm[0], x.__zm[1], x.status, extra);
            });
            return xSend.apply(this, arguments);
          };
        }
    """.trimIndent()

    /** By-hand screen: install the recorder and return everything it has seen since entry [from]. */
    fun manualScript(from: Int): String = """
        (function () {
          ${hookJs()}
          var all = window.__zimNet;
          var start = ($from > all.length) ? 0 : $from;
          var out = [];
          for (var i = start; i < all.length; i++) {
            var n = all[i];
            out.push(n.m + ' ' + n.s + ' ' + n.u + (n.x ? ' ' + n.x : ''));
          }
          return JSON.stringify({ total: all.length, items: out, url: location.href });
        })()
    """.trimIndent()

    /**
     * Script run in the hidden WebView on every poll. Presses the first matching button inside the
     * invite card (never again once [armed], i.e. after a press) and returns the page state, the
     * requests the page sent since the press and Zealy's answers, as a JSON string.
     */
    fun probeScript(armed: Boolean = false): String = """
        (function () {
          var words = ${JSONArray(BUTTON_WORDS)};
          var armed = $armed;
          ${hookJs()}
          var body = document.body;
          var bodyText = ((body && body.innerText) || '') + '';
          var SOCIAL = /(discord|telegram|twitter|reddit|youtube|whatsapp|instagram|group|chat|raffle|giveaway|ticket)/;
          var PROMPT = /(invited you to join|join the community|accept (the |this )?invit)/i;
          var prompt = PROMPT.test(bodyText);
          function label(el) {
            return ((el.innerText || el.textContent || '') + '').trim().replace(/\s+/g, ' ').toLowerCase();
          }
          function visible(el) {
            var r = el.getBoundingClientRect();
            var s = window.getComputedStyle(el);
            return r.width > 2 && r.height > 2 && s.visibility !== 'hidden' && s.display !== 'none';
          }
          // True when the element sits inside a small block of the page that itself contains the
          // invite wording. That is the invite card, not a quest, tab or menu entry that merely
          // starts with "Join".
          function inPrompt(el) {
            var p = el.parentElement;
            for (var d = 0; p && d < 6; d++, p = p.parentElement) {
              var tx = ((p.innerText || '') + '');
              if (tx.length > 600) return false;
              if (PROMPT.test(tx)) return true;
            }
            return false;
          }
          function isJoin(t) {
            if (!t || t.length > 60) return false;
            if (words.indexOf(t) !== -1) return true;
            return /^(join|accept)\b/.test(t) && !SOCIAL.test(t);
          }
          function add(list, el, t) {
            var dlg = !!(el.closest && el.closest('[role=dialog],[aria-modal=true]'));
            list.push({ el: el, t: t, dlg: dlg });
          }
          if (!window.__zimClicked) window.__zimClicked = [];
          var labels = [];
          var candidates = [];
          var nodes = document.querySelectorAll('button, a, [role=button], input[type=submit]');
          for (var i = 0; i < nodes.length; i++) {
            var el = nodes[i];
            var t = label(el);
            if (!t || t.length > 80 || !visible(el)) continue;
            if (labels.length < 25 && labels.indexOf(t) === -1) labels.push(t);
            if (prompt && isJoin(t) && !el.disabled && el.getAttribute('aria-disabled') !== 'true' && inPrompt(el)) {
              add(candidates, el, t);
            }
          }
          // Some buttons are plain elements with a click handler: look for those only if nothing matched.
          if (candidates.length === 0 && prompt) {
            var extra = document.querySelectorAll('div, span, p, li');
            for (var k = 0; k < extra.length && candidates.length === 0; k++) {
              var e2 = extra[k];
              if (e2.children.length > 2) continue;
              var t2 = label(e2);
              if (!isJoin(t2) || !visible(e2)) continue;
              if (window.getComputedStyle(e2).cursor !== 'pointer' || !inPrompt(e2)) continue;
              if (labels.length < 25 && labels.indexOf(t2) === -1) labels.push('[el] ' + t2);
              add(candidates, e2, t2);
            }
          }
          candidates.sort(function (a, b) { return (b.dlg ? 1 : 0) - (a.dlg ? 1 : 0); });
          var pressed = null;
          // At most two presses per page load, so a slow join can never turn into a click spree.
          for (var j = 0; j < candidates.length && !armed && window.__zimClicked.length < 2; j++) {
            var key = location.pathname + '|' + candidates[j].t;
            if (window.__zimClicked.indexOf(key) !== -1) continue;
            window.__zimClicked.push(key);
            window.__zimClickAt = Date.now();
            try { candidates[j].el.click(); pressed = candidates[j].t; } catch (e) {}
            break;
          }
          // Requests since the press. After a page reload the press is remembered by [armed] only.
          var after = (window.__zimClickAt || armed)
            ? window.__zimNet.filter(function (n) { return !window.__zimClickAt || n.t >= window.__zimClickAt - 50; })
            : [];
          return JSON.stringify({
            url: location.href,
            text: bodyText.slice(0, $MAX_TEXT),
            clicked: pressed,
            joinVisible: candidates.length > 0 || prompt,
            buttons: labels,
            net: after.map(function (n) { return n.m + ' ' + n.s + ' ' + n.u; }),
            detail: after.filter(function (n) { return !!n.x; }).map(function (n) { return n.m + ' ' + n.s + ' ' + n.u + ' ' + n.x; }),
            netTotal: window.__zimNet.length
          });
        })()
    """.trimIndent()
}
