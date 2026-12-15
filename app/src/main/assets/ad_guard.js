/**
 * Lightweight Runtime Ad, Popup, Tracker & Clickjacking Guard for In-App Reader WebView
 * - Zero background polling: uses a single debounced MutationObserver + CSS stylesheet
 * - Neutralizes invisible full-viewport tap traps & dynamically injected third-party ad iframes
 * - Protects comic images, smart scroll containers, and legitimate navigation menus
 */
(function () {
    if (window.__mangaAdGuardState) {
        if (window.__mangaAdGuardApply) window.__mangaAdGuardApply(window.__mangaAdGuardState);
        return;
    }

    const state = {
        adBlockEnabled: true,
        popupStrict: true,
        extraCssSelectors: "",
        blockedHosts: [
            "doubleclick.net", "googlesyndication.com", "googleadservices.com", "googletagmanager.com",
            "google-analytics.com", "popads.net", "popcash.net", "exoclick.com", "exosrv.com",
            "magsrv.com", "realsrv.com", "tsyndicate.com",
            "propellerads", "propu.sh", "monetag.com", "adsterra", "highperformanceformat",
            "topcreativeformat", "highcpmgate", "profitablecpmrate", "clickadu", "hilltopads",
            "mgid.com", "adskeeper", "revcontent", "taboola", "outbrain", "admaven",
            "alwingulla", "acscdn.com", "onclickalgo", "onclickmax", "adspyglass",
            "plugrush", "clarity.ms", "hotjar", "mixpanel", "amplitude", "facebook.net", "histats",
            "whos.amung.us", "yandex.ru", "adf.ly", "ouo.io", "linkvertise",
            "ads-pixiv.net", "pixon.ads-pixiv.net", "imp.pixiv.net", "d.pixiv.org",
            "i-mobile.co.jp", "nend.net", "microad.jp", "fluct.jp",
            "genieesspv.jp", "adingo.jp", "gmossp-sp.jp", "ad-stir.com", "im-apps.net"
        ],
        observer: null,
        cleanTimer: null,
        hooksInstalled: false
    };
    window.__mangaAdGuardState = state;

    const BASE_COSMETIC_SELECTORS = [
        "ins.adsbygoogle",
        "[id^='google_ads_']",
        "[id^='div-gpt-ad']",
        ".adsbygoogle",
        ".ad-banner",
        ".ad-container",
        ".ad-wrapper",
        ".ad-overlay",
        ".adsbox",
        ".popup-overlay",
        ".floating-ad",
        ".sticky-ad",
        ".bottom-ad",
        ".interstitial-ad",
        ".popunder-overlay",
        ".OUTBRAIN",
        ".taboola-widget",
        "iframe[src*='doubleclick']",
        "iframe[src*='googlesyndication']",
        "iframe[src*='exoclick']",
        "iframe[src*='magsrv']",
        "iframe[src*='realsrv']",
        "iframe[src*='adsterra']",
        "iframe[src*='propeller']",
        "iframe[src*='hilltop']",
        "iframe[src*='clickadu']",
        "iframe[src*='mgid']",
        "iframe[src*='adskeeper']",
        "iframe[src*='taboola']",
        "iframe[src*='outbrain']",
        "a[href*='popads.']",
        "a[href*='exoclick.']",
        "a[href*='magsrv.']",
        "a[href*='adsterra.']",
        "a[href*='linkvertise.']",
        "a[href*='ouo.io']"
    ];

    function isAdLikeUrl(rawUrl) {
        if (!rawUrl || typeof rawUrl !== "string") return false;
        const lower = rawUrl.toLowerCase();
        if (lower.startsWith("about:blank") && state.popupStrict) return true;
        if (lower.startsWith("javascript:") || lower.startsWith("intent:") || lower.startsWith("market:")) return true;
        for (let i = 0; i < state.blockedHosts.length; i++) {
            if (lower.indexOf(state.blockedHosts[i]) !== -1) return true;
        }
        return /(\/popunder|\/pop\.js|\/clickunder|\/inpagepush|\/g\/collect\?|tracking-pixel|zoneid=)/i.test(lower);
    }

    function sameRegistrableHost(urlA, urlB) {
        try {
            const hA = new URL(urlA, location.href).hostname.toLowerCase().replace(/^www\./, "");
            const hB = new URL(urlB, location.href).hostname.toLowerCase().replace(/^www\./, "");
            if (hA === hB) return true;
            const tailA = hA.split(".").slice(-2).join(".");
            const tailB = hB.split(".").slice(-2).join(".");
            return tailA === tailB && tailA.length > 3;
        } catch (e) {
            return false;
        }
    }

    function applyCosmeticCss() {
        const STYLE_ID = "__manga_adblock_style";
        const existing = document.getElementById(STYLE_ID);
        if (!state.adBlockEnabled) {
            if (existing) existing.remove();
            return;
        }
        if (existing) return;
        const combined = BASE_COSMETIC_SELECTORS.join(", ") + (state.extraCssSelectors ? (", " + state.extraCssSelectors) : "");
        const style = document.createElement("style");
        style.id = STYLE_ID;
        style.textContent = combined + " { display: none !important; visibility: hidden !important; pointer-events: none !important; height: 0 !important; min-height: 0 !important; }";
        (document.head || document.documentElement).appendChild(style);
    }

    function cleanInjectedAdsAndOverlays() {
        if (!state.adBlockEnabled || !document.body) return;

        // 1. Remove injected ad/tracker iframes without touching same-origin reader embeds or Cloudflare turnstile
        document.querySelectorAll("iframe").forEach((frame) => {
            const src = frame.getAttribute("src") || frame.getAttribute("data-src") || "";
            if (src.indexOf("challenges.cloudflare.com") !== -1) return;
            if (isAdLikeUrl(src)) {
                frame.remove();
                return;
            }
            const r = frame.getBoundingClientRect();
            const isTinyTracker = (r.width <= 2 && r.height <= 2) && src && !sameRegistrableHost(src, location.href);
            if (isTinyTracker) {
                frame.remove();
            }
        });

        // 2. Neutralize transparent / click-hijack full-screen overlays common on manga sites
        if (state.popupStrict) {
            const vw = window.innerWidth || 360;
            const vh = window.innerHeight || 720;
            const candidates = document.body.querySelectorAll("body > div, body > a, div[style*='fixed'], a[style*='fixed']");
            candidates.forEach((el) => {
                if (!el || el.id === "manga-smart-scroll-root" || el.id === "image-container" || el.id === "readerarea") return;
                if (el.dataset.mangaOverlayNeutralized === "1") return;
                const st = window.getComputedStyle(el);
                if (!st || (st.position !== "fixed" && st.position !== "absolute")) return;
                const z = parseInt(st.zIndex || "0", 10) || 0;
                if (z < 40) return;

                const rect = el.getBoundingClientRect();
                const coversScreen = rect.width >= vw * 0.55 && rect.height >= vh * 0.45;
                if (!coversScreen) return;

                // Protect comic reader images/canvas & interactive modals with visible content
                if (el.querySelector("img[width], img[data-manga-id], canvas, input, button, video")) return;

                const opacity = parseFloat(st.opacity || "1");
                const bg = (st.backgroundColor || "").replace(/\s+/g, "");
                const isTransparentBg = bg === "transparent" || bg === "rgba(0,0,0,0)" || opacity <= 0.15;
                const isBareAnchorOverlay = el.tagName === "A" && (el.textContent || "").trim().length === 0;
                const isBlankDivOverlay = el.tagName === "DIV" && isTransparentBg && (el.textContent || "").trim().length === 0;

                if (isBareAnchorOverlay || isBlankDivOverlay || opacity <= 0.08) {
                    el.dataset.mangaOverlayNeutralized = "1";
                    el.style.setProperty("pointer-events", "none", "important");
                    el.style.setProperty("display", "none", "important");
                    el.style.setProperty("visibility", "hidden", "important");
                }
            });
        }

        // 3. Hide Pixiv SPA promo/PR containers safely without touching header, navigation, or artwork cards
        cleanPixivPromos();

        // 4. Strip link <a ping> tracking attributes
        document.querySelectorAll("a[ping]").forEach((a) => a.removeAttribute("ping"));
    }

    function cleanPixivPromos() {
        const host = (location.hostname || "").toLowerCase();
        if (host !== "pixiv.net" && !host.endsWith(".pixiv.net")) return;

        // Direct Pixiv ad slots
        document.querySelectorAll("div[id^='adsdk--'], iframe[src*='ads-pixiv'], [data-gtm-recommend-ad]").forEach((el) => {
            if (!el || el.closest("header, nav, [role='banner'], [role='navigation']")) return;
            if (el.dataset.mangaAdHidden === "1") return;
            el.dataset.mangaAdHidden = "1";
            el.style.setProperty("display", "none", "important");
            el.style.setProperty("visibility", "hidden", "important");
            el.style.setProperty("pointer-events", "none", "important");
            el.style.setProperty("height", "0", "important");
            el.style.setProperty("min-height", "0", "important");
        });

        // Compact "PR" badge promo cards/banners injected into Pixiv React feeds
        document.querySelectorAll("span, div, p, small, label").forEach((el) => {
            if (!el || el.children.length > 0) return;
            if ((el.textContent || "").trim() !== "PR") return;
            if (el.closest("header, nav, [role='banner'], [role='navigation'], [role='search']")) return;
            const badgeRect = el.getBoundingClientRect();
            if (badgeRect.width <= 0 || badgeRect.width > 72 || badgeRect.height > 40) return;

            let container = el.parentElement;
            let promoTarget = null;
            for (let depth = 0; depth < 6 && container && container !== document.body; depth++) {
                const tag = container.tagName;
                if (tag === "HEADER" || tag === "NAV" || tag === "MAIN" || tag === "SECTION") break;
                if (container.querySelector("header, nav, input, textarea, [role='search']")) break;
                const artworkLinks = container.querySelectorAll("a[href*='/artworks/']");
                if (artworkLinks.length > 1) break;
                const r = container.getBoundingClientRect();
                const hasPromoTarget = !!container.querySelector("iframe, a[href*='ads-pixiv'], a[href*='/ad/'], a[target='_blank']:not([href*='/artworks/'])");
                if ((hasPromoTarget || artworkLinks.length === 0 || tag === "LI" || tag === "ASIDE" || tag === "ARTICLE") && r.height > 0 && r.height <= 420) {
                    promoTarget = container;
                }
                container = container.parentElement;
            }
            if (promoTarget && promoTarget.dataset.mangaAdHidden !== "1") {
                promoTarget.dataset.mangaAdHidden = "1";
                promoTarget.style.setProperty("display", "none", "important");
                promoTarget.style.setProperty("visibility", "hidden", "important");
                promoTarget.style.setProperty("pointer-events", "none", "important");
                promoTarget.style.setProperty("height", "0", "important");
                promoTarget.style.setProperty("min-height", "0", "important");
                promoTarget.style.setProperty("margin", "0", "important");
                promoTarget.style.setProperty("padding", "0", "important");
            }
        });
    }

    function scheduleClean() {
        if (!state.adBlockEnabled) return;
        clearTimeout(state.cleanTimer);
        state.cleanTimer = setTimeout(() => {
            if (typeof window.requestIdleCallback === "function") {
                window.requestIdleCallback(cleanInjectedAdsAndOverlays, { timeout: 600 });
            } else {
                cleanInjectedAdsAndOverlays();
            }
        }, 450);
    }

    function installRuntimeHooksOnce() {
        if (state.hooksInstalled) return;
        state.hooksInstalled = true;

        const origOpen = window.open;
        window.open = function (url, target, features) {
            if (state.adBlockEnabled) {
                const urlStr = url ? String(url) : "";
                if (state.popupStrict || isAdLikeUrl(urlStr)) {
                    if (urlStr && !isAdLikeUrl(urlStr) && sameRegistrableHost(urlStr, location.href) && !state.popupStrict) {
                        return origOpen.apply(this, arguments);
                    }
                    return {
                        closed: true,
                        focus: function () {},
                        blur: function () {},
                        close: function () {},
                        location: { href: "" }
                    };
                }
            }
            return origOpen.apply(this, arguments);
        };

        if (navigator && typeof navigator.sendBeacon === "function") {
            const origBeacon = navigator.sendBeacon.bind(navigator);
            navigator.sendBeacon = function (url, data) {
                if (state.adBlockEnabled && isAdLikeUrl(String(url || ""))) {
                    return true;
                }
                return origBeacon(url, data);
            };
        }

        const obs = new MutationObserver((mutations) => {
            if (!state.adBlockEnabled) return;
            for (let i = 0; i < mutations.length; i++) {
                const added = mutations[i].addedNodes;
                if (added && added.length > 0) {
                    scheduleClean();
                    break;
                }
            }
        });
        if (document.body || document.documentElement) {
            obs.observe(document.body || document.documentElement, { childList: true, subtree: true });
        }
        state.observer = obs;
    }

    window.__mangaAdGuardApply = function (cfg) {
        if (cfg) {
            state.adBlockEnabled = !!cfg.adBlockEnabled;
            state.popupStrict = !!cfg.popupStrict;
            if (typeof cfg.extraCssSelectors === "string") {
                state.extraCssSelectors = cfg.extraCssSelectors;
            }
        }
        installRuntimeHooksOnce();
        applyCosmeticCss();
        if (state.adBlockEnabled) {
            cleanInjectedAdsAndOverlays();
            scheduleClean();
        }
    };

    window.__mangaAdGuardApply(state);
})();
