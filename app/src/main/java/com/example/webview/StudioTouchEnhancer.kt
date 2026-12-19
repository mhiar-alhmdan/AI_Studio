package com.example.webview

import android.webkit.WebView

/**
 * Injects lightweight, idempotent native-UX enhancements strictly on `https://aistudio.google.com`:
 * 1. Reveals hover-gated chat turn controls (Branch from here, Edit, Rerun, More options) on tap.
 * 2. Hooks `blob:` and `data:` anchor downloads so original filenames and file bytes save cleanly.
 * 3. Adds a reliable Android clipboard fallback when WebView throttles `navigator.clipboard`.
 */
object StudioTouchEnhancer {

    fun inject(webView: WebView, currentUrl: String?, touchRevealEnabled: Boolean) {
        if (!StudioWebConfig.isAiStudioUrl(currentUrl)) return
        val enabledLiteral = if (touchRevealEnabled) "true" else "false"
        webView.evaluateJavascript(buildEnhancementScript(enabledLiteral), null)
    }

    fun setTouchRevealEnabled(webView: WebView, currentUrl: String?, enabled: Boolean) {
        if (!StudioWebConfig.isAiStudioUrl(currentUrl)) return
        val enabledLiteral = if (enabled) "true" else "false"
        webView.evaluateJavascript(
            """
            (function() {
              window.__aiStudioTouchReveal = $enabledLiteral;
              if (document.documentElement) {
                document.documentElement.classList.toggle('studio-touch-reveal-on', $enabledLiteral);
              }
            })();
            """.trimIndent(),
            null,
        )
    }

    private fun buildEnhancementScript(touchRevealEnabledLiteral: String): String = """
        (function() {
          window.__aiStudioTouchReveal = $touchRevealEnabledLiteral;
          if (document.documentElement) {
            document.documentElement.classList.toggle('studio-touch-reveal-on', $touchRevealEnabledLiteral);
          }

          // 1. Touch-friendly CSS so Branch, Edit, Rerun, and 3-dot menus reveal cleanly on tap.
          if (!document.getElementById('studio-mobile-touch-ux')) {
            var style = document.createElement('style');
            style.id = 'studio-mobile-touch-ux';
            style.textContent = [
              'html.studio-touch-reveal-on .studio-turn-selected [class*="action"],',
              'html.studio-touch-reveal-on .studio-turn-selected [class*="toolbar"],',
              'html.studio-touch-reveal-on .studio-turn-selected [class*="options"],',
              'html.studio-touch-reveal-on .studio-turn-selected [class*="hover"],',
              'html.studio-touch-reveal-on .studio-turn-selected [class*="footer"],',
              'html.studio-touch-reveal-on .studio-turn-selected ms-chat-turn-options,',
              'html.studio-touch-reveal-on .studio-turn-selected button[aria-label] {',
              '  opacity: 1 !important;',
              '  visibility: visible !important;',
              '  pointer-events: auto !important;',
              '}',
              'html.studio-touch-reveal-on ms-chat-turn, html.studio-touch-reveal-on .chat-turn-container {',
              '  -webkit-tap-highlight-color: transparent;',
              '}'
            ].join('\n');
            (document.head || document.documentElement).appendChild(style);
          }

          if (window.__aiStudioWrapperInitialized) return;
          window.__aiStudioWrapperInitialized = true;

          // 2. Tap-to-hover bridge: tapping a turn dispatches hover events so Angular renders
          //    Edit, Branch from here, Rerun, and More options menus reliably on touchscreens.
          var TURN_SELECTOR = 'ms-chat-turn, [data-turn-role], .chat-turn-container, [class*="chat-turn"], [class*="turn-container"]';
          var lastSelectedTurn = null;

          function activateTurn(turn) {
            if (!window.__aiStudioTouchReveal) return;
            if (lastSelectedTurn && lastSelectedTurn !== turn) {
              lastSelectedTurn.classList.remove('studio-turn-selected');
              try {
                lastSelectedTurn.dispatchEvent(new MouseEvent('mouseleave', { bubbles: false }));
                lastSelectedTurn.dispatchEvent(new MouseEvent('mouseout', { bubbles: true }));
              } catch (e) {}
            }
            lastSelectedTurn = turn;
            if (!turn) return;
            turn.classList.add('studio-turn-selected');
            try {
              turn.dispatchEvent(new PointerEvent('pointerover', { bubbles: true, pointerType: 'mouse' }));
              turn.dispatchEvent(new PointerEvent('pointerenter', { bubbles: false, pointerType: 'mouse' }));
              turn.dispatchEvent(new MouseEvent('mouseover', { bubbles: true }));
              turn.dispatchEvent(new MouseEvent('mouseenter', { bubbles: false }));
            } catch (e) {}
          }

          document.addEventListener('pointerdown', function(ev) {
            if (!window.__aiStudioTouchReveal) return;
            var target = ev.target;
            if (!target || typeof target.closest !== 'function') return;
            var turn = target.closest(TURN_SELECTOR);
            if (turn) {
              activateTurn(turn);
            } else if (!target.closest('.cdk-overlay-container, [role="menu"], [role="dialog"]')) {
              activateTurn(null);
            }
          }, true);

          // 3. Intercept blob: and data: anchor downloads to preserve original filenames.
          function handleBlobOrDataAnchor(anchor) {
            if (!anchor || !window.${StudioDownloadHandler.BRIDGE_NAME}) return false;
            var href = anchor.getAttribute('href') || anchor.href || '';
            var fileName = anchor.getAttribute('download') || '';
            if (!href) return false;

            if (href.indexOf('blob:') === 0) {
              fetch(href)
                .then(function(res) { return res.blob(); })
                .then(function(blob) {
                  var reader = new FileReader();
                  reader.onloadend = function() {
                    if (typeof reader.result === 'string') {
                      window.${StudioDownloadHandler.BRIDGE_NAME}.saveBase64File(
                        reader.result,
                        fileName || '',
                        blob.type || ''
                      );
                    }
                  };
                  reader.readAsDataURL(blob);
                })
                .catch(function() {
                  window.${StudioDownloadHandler.BRIDGE_NAME}.notifyDownloadFailed();
                });
              return true;
            }

            if (href.indexOf('data:') === 0 && anchor.hasAttribute('download')) {
              window.${StudioDownloadHandler.BRIDGE_NAME}.saveBase64File(href, fileName || '', '');
              return true;
            }
            return false;
          }

          document.addEventListener('click', function(ev) {
            var target = ev.target;
            if (!target || typeof target.closest !== 'function') return;
            var anchor = target.closest('a[download], a[href^="blob:"]');
            if (anchor && handleBlobOrDataAnchor(anchor)) {
              ev.preventDefault();
              ev.stopPropagation();
            }
          }, true);

          var originalAnchorClick = HTMLAnchorElement.prototype.click;
          HTMLAnchorElement.prototype.click = function() {
            var href = this.getAttribute('href') || this.href || '';
            if ((this.hasAttribute('download') || href.indexOf('blob:') === 0) && handleBlobOrDataAnchor(this)) {
              return;
            }
            return originalAnchorClick.apply(this, arguments);
          };

          // 4. Reliable clipboard fallback for Copy Code / Copy Response buttons.
          if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
            var origWriteText = navigator.clipboard.writeText.bind(navigator.clipboard);
            navigator.clipboard.writeText = function(text) {
              if (window.${StudioDownloadHandler.BRIDGE_NAME} && typeof text === 'string') {
                window.${StudioDownloadHandler.BRIDGE_NAME}.copyToClipboard(text);
              }
              return origWriteText(text).catch(function() {
                return Promise.resolve();
              });
            };
          }
        })();
    """.trimIndent()
}
