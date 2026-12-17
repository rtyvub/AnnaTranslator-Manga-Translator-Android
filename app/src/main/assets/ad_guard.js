/**
 * Lightweight Runtime Ad, Popup, Tracker & Clickjacking Guard for In-App Reader WebView
 * - Zero background polling: uses a single debounced MutationObserver + CSS stylesheet
 * - Neutralizes invisible full-viewport tap traps & dynamically injected third-party ad iframes
 * - Protects comic images, smart scroll containers, and legitimate navigation menus
 */
(function () {
    const boot = window.__mangaAdGuardBoot;
    function isHostInAllowlist(host, allowlistHosts) {
        if (!host || !Array.isArray(allowlistHosts) || allowlistHosts.length === 0) return false;
        const clean = String(host).toLowerCase().replace(/^www\./, "");
        for (let i = 0; i < allowlistHosts.length; i++) {
            const allow = String(allowlistHosts[i] || "").toLowerCase().replace(/^www\./, "");
            if (allow && (clean === allow || clean.endsWith("." + allow))) return true;
        }
        return false;
    }

    if (window.__mangaAdGuardState) {
        if (window.__mangaAdGuardApply) window.__mangaAdGuardApply(window.__mangaAdGuardState);
        return;
    }

    const bootAllowlisted = !!(boot && isHostInAllowlist(location.hostname, boot.allowlistHosts));
    const state = {
        adBlockEnabled: boot ? (!!boot.adBlockEnabled && !bootAllowlisted) : true,
        popupStrict: boot ? (!!boot.popupStrict && !bootAllowlisted) : true,
        extraCssSelectors: "",
        lastExtraCssText: "",
        blockedHosts: [
            "doubleclick.net", "googlesyndication.com", "googleadservices.com", "googletagmanager.com",
            "google-analytics.com", "popads.net", "popcash.net", "exoclick.com", "exosrv.com",
            "magsrv.com", "realsrv.com", "tsyndicate.com", "tsyndicate.net", "pemsrv.com",
            "propellerads", "propu.sh", "monetag.com", "adsterra", "highperformanceformat",
            "topcreativeformat", "highcpmgate", "profitablecpmrate", "effectivecpmrate",
            "highrevenuegate", "toprevenuegate", "clickadu", "clickadilla", "hilltopads",
            "juicyads.com", "jads.co", "trafficjunky", "trafficstars", "eroadvertising",
            "traffichaus", "crakrevenue", "adtng.com", "a-ads.com", "coinzilla.com",
            "mgid.com", "adskeeper", "revcontent", "taboola", "outbrain", "admaven",
            "alwingulla", "acscdn.com", "onclickalgo", "onclickmax", "adspyglass",
            "plugrush", "adxad.com", "pushub.net", "notifpush.com", "rtmark.net", "zpush.net",
            "adbro.me", "adplus.co.id", "innity.", "bongacams.com", "chaturbate.com",
            "stripchat.com", "livejasmin.com",
            "clarity.ms", "hotjar", "mixpanel", "amplitude", "facebook.net", "histats",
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
        ".adsbyexoclick",
        ".advertisement",
        "section.advertisement",
        ".ads-box",
        ".ad-slot",
        ".ad-unit",
        ".ad-block",
        ".banner-ad",
        ".sticky-footer-ad",
        ".bottom-banner",
        ".mobile-ad",
        "div[data-zone]",
        "iframe[src*='doubleclick']",
        "iframe[src*='googlesyndication']",
        "iframe[src*='exoclick']",
        "iframe[src*='magsrv']",
        "iframe[src*='realsrv']",
        "iframe[src*='tsyndicate']",
        "iframe[src*='pemsrv']",
        "iframe[src*='adsterra']",
        "iframe[src*='propeller']",
        "iframe[src*='hilltop']",
        "iframe[src*='clickadu']",
        "iframe[src*='juicyads']",
        "iframe[src*='trafficjunky']",
        "iframe[src*='trafficstars']",
        "iframe[src*='mgid']",
        "iframe[src*='adskeeper']",
        "iframe[src*='taboola']",
        "iframe[src*='outbrain']",
        "a[href*='popads.']",
        "a[href*='exoclick.']",
        "a[href*='exosrv.']",
        "a[href*='magsrv.']",
        "a[href*='realsrv.']",
        "a[href*='syndication.']",
        "a[href*='juicyads.']",
        "a[href*='trafficjunky.']",
        "a[href*='trafficstars.']",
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

    function isValidCssSelector(sel) {
        if (!sel || sel.length > 180) return false;
        try {
            if (!window.__mangaSelectorTester) {
                window.__mangaSelectorTester = document.createDocumentFragment();
            }
            window.__mangaSelectorTester.querySelector(sel);
            return true;
        } catch (e) {
            return false;
        }
    }

    function applyCosmeticCss() {
        const STYLE_ID = "__manga_adblock_style";
        const EXTRA_STYLE_ID = "__manga_adblock_extra_style";
        const existingBase = document.getElementById(STYLE_ID);
        const existingExtra = document.getElementById(EXTRA_STYLE_ID);
        const hideCss = " { display: none !important; visibility: hidden !important; pointer-events: none !important; height: 0 !important; min-height: 0 !important; max-height: 0 !important; overflow: hidden !important; margin: 0 !important; padding: 0 !important; }";

        if (!state.adBlockEnabled) {
            if (existingBase) existingBase.remove();
            if (existingExtra) existingExtra.remove();
            state.lastExtraCssText = "";
            return;
        }

        const parent = document.head || document.documentElement;
        if (!parent) return;

        if (!existingBase) {
            const style = document.createElement("style");
            style.id = STYLE_ID;
            style.textContent = BASE_COSMETIC_SELECTORS.join(", ") + hideCss;
            parent.appendChild(style);
        }

        const rawExtra = (state.extraCssSelectors || "").trim();
        if (rawExtra === state.lastExtraCssText && (!rawExtra || existingExtra)) {
            return;
        }
        state.lastExtraCssText = rawExtra;

        if (!rawExtra) {
            if (existingExtra) existingExtra.remove();
            return;
        }

        // Validate and chunk extra selectors so one malformed EasyList selector never invalidates the entire stylesheet
        const parts = rawExtra.split(",");
        const validSelectors = [];
        for (let i = 0; i < parts.length; i++) {
            const s = parts[i].trim();
            if (s && isValidCssSelector(s)) {
                validSelectors.push(s);
            }
        }
        if (validSelectors.length === 0) {
            if (existingExtra) existingExtra.remove();
            return;
        }

        const cssBlocks = [];
        for (let i = 0; i < validSelectors.length; i += 20) {
            cssBlocks.push(validSelectors.slice(i, i + 20).join(", ") + hideCss);
        }

        const extraEl = existingExtra || document.createElement("style");
        extraEl.id = EXTRA_STYLE_ID;
        extraEl.textContent = cssBlocks.join("\n");
        if (!existingExtra) {
            parent.appendChild(extraEl);
        }
    }

    function hideElementSafely(el) {
        if (!el || el.dataset.mangaOverlayNeutralized === "1") return;
        el.dataset.mangaOverlayNeutralized = "1";
        el.style.setProperty("pointer-events", "none", "important");
        el.style.setProperty("display", "none", "important");
        el.style.setProperty("visibility", "hidden", "important");
        el.style.setProperty("height", "0", "important");
        el.style.setProperty("min-height", "0", "important");
        el.style.setProperty("max-height", "0", "important");
        el.style.setProperty("margin", "0", "important");
        el.style.setProperty("padding", "0", "important");
    }

    function containsProtectedContent(el) {
        if (!el) return true;
        if (el.id === "manga-smart-scroll-root" || el.id === "image-container" || el.id === "readerarea") return true;
        if (el.closest("header, nav, [role='banner'], [role='navigation'], [role='search'], #manga-smart-scroll-root")) return true;
        if (el.querySelector("img[data-manga-id], canvas, input, textarea, [role='search']")) return true;
        const imgs = el.querySelectorAll("img");
        for (let i = 0; i < imgs.length; i++) {
            const nw = imgs[i].naturalWidth || 0;
            const nh = imgs[i].naturalHeight || 0;
            if (nw >= 420 && nh >= 420) return true;
        }
        return false;
    }

    function cleanInjectedAdsAndOverlays() {
        if (!state.adBlockEnabled || !document.body) return;

        // 1. Remove injected ad/tracker iframes without touching same-origin reader embeds or Cloudflare turnstile
        document.querySelectorAll("iframe").forEach((frame) => {
            if (frame.closest("#manga-smart-scroll-root")) return;
            const src = frame.getAttribute("src") || frame.getAttribute("data-src") || "";
            if (src.indexOf("challenges.cloudflare.com") !== -1 || src.indexOf("hcaptcha.com") !== -1 || src.indexOf("recaptcha.net") !== -1) return;
            if (isAdLikeUrl(src)) {
                frame.remove();
                return;
            }
            const srcdoc = frame.getAttribute("srcdoc") || "";
            if (srcdoc && isAdLikeUrl(srcdoc)) {
                frame.remove();
                return;
            }
            const r = frame.getBoundingClientRect();
            const isTinyTracker = (r.width <= 4 && r.height <= 4) && src && !sameRegistrableHost(src, location.href);
            const isUnboundedBlankAd = (!src || src === "about:blank") && (frame.id.indexOf("ad") !== -1 || frame.className.indexOf("ad") !== -1);
            if (isTinyTracker || isUnboundedBlankAd) {
                frame.remove();
            }
        });

        // 2. Hide explicit third-party ad-network banner links & wrapping ad slots
        document.querySelectorAll("a[href]").forEach((link) => {
            if (link.closest("header, nav, [role='banner'], [role='navigation'], #manga-smart-scroll-root")) return;
            const href = link.getAttribute("href") || "";
            if (!isAdLikeUrl(href) || sameRegistrableHost(href, location.href)) return;
            if (containsProtectedContent(link)) return;
            const wrap = link.closest(".advertisement, section.advertisement, .ad-banner, .ad-container, .ad-wrapper, .ad-slot, [data-zone]");
            if (wrap && !containsProtectedContent(wrap)) {
                hideElementSafely(wrap);
            } else {
                hideElementSafely(link);
            }
        });

        // 3. Neutralize transparent tap-traps & sticky/floating banner overlays common on manga sites
        const vw = window.innerWidth || 360;
        const vh = window.innerHeight || 720;
        const adClassRe = /(?:^|[\s_-])(adsby|ad-banner|ad-overlay|ad-container|ad-wrapper|ad-slot|floating-ad|sticky-ad|bottom-ad|interstitial-ad|popunder|advertisement|exoclick|adsterra|juicyads)(?:$|[\s_-])/i;
        const candidates = document.body.querySelectorAll("body > div, body > a, body > section, body > aside, div[style*='fixed'], a[style*='fixed'], div[style*='sticky'], ins, [data-zone]");
        candidates.forEach((el) => {
            if (!el || el.dataset.mangaOverlayNeutralized === "1") return;
            if (containsProtectedContent(el)) return;
            const st = window.getComputedStyle(el);
            if (!st) return;

            const isFixedOrSticky = st.position === "fixed" || st.position === "sticky";
            const isAbs = st.position === "absolute";
            const rect = el.getBoundingClientRect();
            if (rect.width <= 0 || rect.height <= 0) return;

            const idAndClass = ((el.id || "") + " " + (typeof el.className === "string" ? el.className : "")).toLowerCase();
            if (adClassRe.test(idAndClass) && !el.querySelector("img[data-manga-id], canvas")) {
                hideElementSafely(el);
                return;
            }

            if (isFixedOrSticky) {
                const z = parseInt(st.zIndex || "0", 10) || 0;
                const isFloatingStrip = rect.height >= 28 && rect.height <= 240 && (rect.bottom >= vh - 260 || rect.top <= 160);
                if (isFloatingStrip && z >= 10) {
                    const extLinks = el.querySelectorAll("a[target='_blank'][href]");
                    let hasExternalAdTarget = false;
                    extLinks.forEach((a) => {
                        const h = a.getAttribute("href") || "";
                        if (h && (isAdLikeUrl(h) || (!sameRegistrableHost(h, location.href) && h.indexOf("http") === 0 && !el.querySelector("nav, input")))) {
                            hasExternalAdTarget = true;
                        }
                    });
                    if (hasExternalAdTarget || el.querySelector("iframe")) {
                        hideElementSafely(el);
                        return;
                    }
                }
            }

            if (state.popupStrict && (isFixedOrSticky || isAbs)) {
                const z = parseInt(st.zIndex || "0", 10) || 0;
                if (z < 25) return;
                const coversScreen = rect.width >= vw * 0.50 && rect.height >= vh * 0.40;
                if (!coversScreen) return;
                if (el.querySelector("button, video, img[width]")) return;

                const opacity = parseFloat(st.opacity || "1");
                const bg = (st.backgroundColor || "").replace(/\s+/g, "");
                const isTransparentBg = bg === "transparent" || bg === "rgba(0,0,0,0)" || opacity <= 0.15;
                const isBareAnchorOverlay = el.tagName === "A" && (el.textContent || "").trim().length === 0;
                const isBlankDivOverlay = el.tagName === "DIV" && isTransparentBg && (el.textContent || "").trim().length === 0;

                if (isBareAnchorOverlay || isBlankDivOverlay || opacity <= 0.08) {
                    hideElementSafely(el);
                }
            }
        });

        // 4. Hide Pixiv SPA promo/PR containers safely without touching header, navigation, or artwork cards
        cleanPixivPromos();

        // 5. Strip link <a ping> tracking attributes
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
            const elapsed = Date.now() - (state.lastScrollAt || 0);
            if (elapsed < 480) {
                scheduleClean();
                return;
            }
            if (typeof window.requestIdleCallback === "function") {
                window.requestIdleCallback(cleanInjectedAdsAndOverlays, { timeout: 600 });
            } else {
                cleanInjectedAdsAndOverlays();
            }
        }, 480);
    }

    function installRuntimeHooksOnce() {
        if (state.hooksInstalled) return;
        state.hooksInstalled = true;
        state.lastScrollAt = 0;

        window.addEventListener("scroll", function () {
            state.lastScrollAt = Date.now();
        }, { passive: true });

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

        // Defuse synthetic detached <a target="_blank">.click() popunder scripts
        if (window.HTMLAnchorElement && HTMLAnchorElement.prototype && typeof HTMLAnchorElement.prototype.click === "function") {
            const origAnchorClick = HTMLAnchorElement.prototype.click;
            HTMLAnchorElement.prototype.click = function () {
                if (state.adBlockEnabled) {
                    const href = this.getAttribute("href") || this.href || "";
                    const isBlankTarget = (this.target || "").toLowerCase() === "_blank";
                    if (isAdLikeUrl(href)) return;
                    if (state.popupStrict && isBlankTarget && href && !sameRegistrableHost(href, location.href) && !this.isConnected) {
                        return;
                    }
                }
                return origAnchorClick.apply(this, arguments);
            };
        }

        // Quietly deny push-notification prompt spam when strict popup protection is active
        if (window.Notification && typeof window.Notification.requestPermission === "function") {
            const origReqPerm = window.Notification.requestPermission.bind(window.Notification);
            window.Notification.requestPermission = function () {
                if (state.adBlockEnabled && state.popupStrict) {
                    return Promise.resolve("denied");
                }
                return origReqPerm.apply(this, arguments);
            };
        }

        const obsRoot = document.body || document.documentElement;
        if (obsRoot && !state.observer) {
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
            obs.observe(obsRoot, { childList: true, subtree: true });
            state.observer = obs;
        }
    }

    function attachObserverIfReady() {
        if (state.observer) return;
        const obsRoot = document.body || document.documentElement;
        if (!obsRoot) return;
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
        obs.observe(obsRoot, { childList: true, subtree: true });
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
        attachObserverIfReady();
        applyCosmeticCss();
        if (state.adBlockEnabled) {
            cleanInjectedAdsAndOverlays();
            scheduleClean();
        }
    };

    if (document.documentElement) {
        window.__mangaAdGuardApply(state);
    } else {
        installRuntimeHooksOnce();
        document.addEventListener("DOMContentLoaded", function () {
            window.__mangaAdGuardApply(state);
        }, { once: true });
    }
})();
