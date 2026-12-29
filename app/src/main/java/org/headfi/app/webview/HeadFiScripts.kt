package org.headfi.app.webview

/**
 * Decorate only the site chrome. XenForo owns every form, overlay, navigation
 * item, editor and user preference, including the "Stay logged in" checkbox.
 */
internal object HeadFiScripts {
    fun page(dark: Boolean, black: Boolean, blockAds: Boolean, original: Boolean): String {
        val css = if (original) "" else buildString {
            append(styles(dark, black))
            if (blockAds) append(AD_SPACE)
        }
        return """
            (function () {
              if (window.top !== window ||
                  (location.origin !== 'https://www.head-fi.org' &&
                   location.origin !== 'https://head-fi.org')) return;
              var root = document.documentElement;
              if (!root || !document.body ||
                  root.dataset.template === 'hfbot_challenge_widget' ||
                  document.body.dataset.template === 'hfbot_challenge_widget' ||
                  document.querySelector('#challenge-form')) return;

              var id = 'headfi-android-theme';
              var style = document.getElementById(id);
              var css = `$css`;
              if (!css) {
                if (style) style.remove();
              } else {
                if (!style) {
                  style = document.createElement('style');
                  style.id = id;
                  (document.head || root).appendChild(style);
                }
                if (style.textContent !== css) style.textContent = css;
              }

              // Don't report a guest session from an interstitial or an attachment.
              if (!root.hasAttribute('data-logged-in') &&
                  !(window.XF && XF.config && XF.config.userId != null)) return;
              function snapshot() {
                var config = (window.XF && XF.config) || {};
                var signedIn = root.dataset.loggedIn === 'true' || config.userId > 0;
                var counts = config.visitorCounts || {};
                var member = document.querySelector('.p-navgroup-link--user');
                var name = member && member.querySelector('.p-navgroup-linkText');
                var avatar = member && member.querySelector('.avatar img');
                function count(selector, fallback) {
                  var badge = document.querySelector(selector);
                  var value = badge && badge.getAttribute('data-badge');
                  return parseInt(value != null ? value : fallback, 10) || 0;
                }
                return {
                  signedIn: Boolean(signedIn),
                  username: signedIn && name ? name.textContent.trim() : '',
                  userId: signedIn ? Number(config.userId || (member && member.dataset.userId) || 0) : 0,
                  avatar: signedIn && avatar ? avatar.src : '',
                  alerts: signedIn ? count('.p-navgroup-link--alerts', counts.alerts_unviewed) : 0,
                  messages: signedIn ? count('.p-navgroup-link--conversations', counts.conversations_unread) : 0
                };
              }

              if (window.HeadFiStatus && !window.__headFiStatusObserver) {
                var observer = new MutationObserver(function () {
                  window.HeadFiStatus.postMessage(JSON.stringify(snapshot()));
                });
                observer.observe(root, {
                  attributes: true, subtree: true,
                  attributeFilter: ['data-badge', 'data-logged-in']
                });
                window.__headFiStatusObserver = observer;
              }
              return snapshot();
            })()
        """.trimIndent()
    }

    private fun styles(dark: Boolean, black: Boolean): String {
        val base = if (!dark) "#eff8f7" else if (black) "#000000" else "#0b1820"
        val card = if (!dark) "#ffffff" else if (black) "#0b1013" else "#11252f"
        val raised = if (!dark) "#e2f2f0" else "#19343d"
        val text = if (!dark) "#142c32" else "#e5f6f7"
        val muted = if (!dark) "#475f65" else "#aec5ca"
        val accent = if (!dark) "#006d63" else "#7ce4d2"
        val line = if (!dark) "#d2e4e3" else "#2a424b"
        val glass = if (!dark) "rgba(252,255,255,.93)" else "rgba(14,34,44,.94)"
        return """
            html, body, body > div:not([class]):not([role]), .p-pageWrapper,
            .p-body, .p-body-inner, #mainbody-actual, .p-body-content,
            .p-body-pageContent, .head-fi_master_border:not(.p-title),
            .block-outer, .block--scSearch, .block--hfcSearch,
            .p-body-inner > .block, .p-body-inner > .block > .block-container,
            .p-body > div:not([class]), .p-body-inner > div:not([class]),
            .p-pageWrapper > div:not([class]), .p-body-pageContent > div:not([class]) {
              background-color: $base !important;
              color: $text !important;
              border-color: $line !important;
            }
            .block--scSearch, .block--hfcSearch, .block--scSearch .block-container {
              border-radius: 22px !important;
              background-color: $raised !important;
              color: $text !important;
            }
            .structItem-minor > a, .structItem-minor a:not(.button), .categoryList a:not(.button),
            .p-body-sidebar .blockLink, .block--scSearch h1, .block--scSearch h2, .block--scSearch h3,
            .block--scSearch .block-header, .block--hfcSearch h2,
            .block-filterBar .filterBar-menuTrigger, .block-minorHeader a,
            .p-body-sideNav .categoryList-link, .p-body-sideNav .blockLink, .block-body .categoryList-link,
            .p-body-sidebar .block-body a:not(.button), .block-filterBar a:not(.button),
            .p-body .block-row a:not(.button):not(.label), .p-body .contentRow-main > a:not(.button),
            .p-body .bbWrapper a:not(.button):not(.label), .p-body .blockMessage a:not(.button) {
              color: $accent !important;
            }
            .input::placeholder, .input input::placeholder, .inputGroup input::placeholder,
            .block--scSearch input::placeholder, .block--hfcSearch input::placeholder {
              color: $muted !important;
              opacity: 1 !important;
            }
            .pageNav-jump, .pageNav-page, .pageNavSimple-el, .button.button--link,
            .blockLink, .tabs .tabs-tab, .categoryList-count, .categoryList-label {
              background: $raised !important;
              color: $text !important;
              border-color: $line !important;
            }
            .pageNav-page > a { color: inherit !important; }
            .pageNav-page--current, .blockLink.is-selected, .tabs .tabs-tab.is-active {
              color: #ffffff !important; background: #006d63 !important;
            }
            .p-body-inner .fr-wrapper, .p-body-inner .fr-element, .fr-toolbar, .fr-box,
            .fr-toolbar .fr-command, .fr-popup .fr-command {
              color: $text !important;
              background-color: $card !important;
              border-color: $line !important;
            }
            .fr-toolbar .fr-command svg path { fill: $text !important; }
            .fr-toolbar .fr-command.fr-active svg path { fill: $accent !important; }
            .p-body-inner .p-body-main {
              background-color: $base !important;
              color: $text !important;
            }
            .block-container, .blockMessage, .message-inner, .message-cell,
            .structItemContainer, .structItem, .node-body, .block-body, .block-row,
            .menu-content, .offCanvasMenu-content, .overlay, .overlay-title,
            .head-fi_background-solid, .p-body-sidebar .block-container {
              color: $text !important;
              background-color: $card !important;
              border-color: $line !important;
            }
            .block-container, .blockMessage, .menu-content, .overlay {
              border-radius: 18px !important;
              box-shadow: 0 4px 20px rgba(6,43,53,.065) !important;
            }
            .block-header, .block-minorHeader, .block-filterBar, .block-footer,
            .message-attribution, .tabs--standalone, .bbCodeBlock, .bbCodeBlock-content,
            .bbCodeBlock-title, .formRow > dt, .formSubmitRow-bar {
              color: $text !important;
              background: $raised !important;
              border-color: $line !important;
            }
            .block-header:first-child, .block-minorHeader:first-child {
              border-radius: 17px 17px 0 0 !important;
            }
            .p-nav, .p-sectionLinks, .p-footer {
              background: #114349 !important;
              color: #ebfffb !important;
            }
            .p-nav a:not(.button), .p-sectionLinks a:not(.button), .p-footer a:not(.button) {
              color: inherit !important;
            }
            .p-navEl.is-selected {
              background-color: #bcf2e8 !important;
              color: #103d40 !important;
              border-radius: 14px 14px 0 0;
            }
            .menu-content, .overlay-title {
              background-color: $glass !important;
              -webkit-backdrop-filter: blur(18px) saturate(130%);
              backdrop-filter: blur(18px) saturate(130%);
            }
            .message-userDetails a.username:not([style]), .message-body a:not(.button),
            .block-header a:not(.button), .node-title a, .structItem-title a:not(.label),
            .p-breadcrumbs a, .contentRow-title a, .menu-linkRow, .menu-content a:not(.button) {
              color: $accent !important;
            }
            .memberHeader-main, .memberHeader-content, .memberHeader-blurb,
            .memberHeader-stats, .memberTooltip-header, .memberTooltip-body {
              color: $text !important;
              background-color: $card !important;
              border-color: $line !important;
            }
            .memberHeader-content .pairs > dd, .memberHeader-content .u-dt,
            .memberHeader-content .memberHeader-name, .memberHeader-content .userTitle {
              color: $text !important;
            }
            .memberHeader-main .username:not([style]) { color: $accent !important; }
            .p-body .p-title {
              background: linear-gradient(120deg, $raised, $card) !important;
              border: 1px solid $line !important;
              border-radius: 18px !important;
            }
            .p-body .p-title-value, .p-body .p-title-value > a:not(.button) {
              color: $text !important;
              text-shadow: none !important;
            }
            .p-body .p-title-description, .p-description, .message-body, .message-name,
            .node-title, .structItem-title, .formRow-label, .menu-header, .overlay-title {
              color: $text !important;
            }
            .u-muted, .structItem-minor, .node-description, .pairs > dt, .message-attribution a {
              color: $muted !important;
            }
            .button.button--primary:not([disabled]), a.button.button--primary {
              background: #006d63 !important;
              border-color: #006d63 !important;
              color: #ffffff !important;
              border-radius: 20px !important;
            }
            .input:not([type=color]), .inputGroup-text, .inputChoices .input, .inputGroup .input {
              color-scheme: ${if (dark) "dark" else "light"};
              background-color: $card !important;
              border-color: $muted !important;
              color: $text !important;
            }
            .input:focus-visible, button:focus-visible, a:focus-visible {
              outline: 2px solid $accent;
              outline-offset: 2px;
            }
        """.trimIndent()
    }

    private const val AD_SPACE = """
        #ultra_leaderboard_1, #ultra_leaderboard_2, #sidekick_mobile_1, #sidekick_mobile_2,
        .head-fi_spnsr_dfp_takeover_layer, .head-fi_spnsr_flxbx_sdbr,
        .head-fi_spnsr_flxbx_bnnr, .head-fi_spnsr_flxbx_flld { display:none !important; }
    """
}
