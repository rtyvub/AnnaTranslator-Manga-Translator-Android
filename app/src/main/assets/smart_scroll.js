/**
 * Smart Comic Scrolling Enhancer (User-Controlled — strictly OFF unless enabled by user)
 * - Supports Vertical Continuous Webtoon/Manhwa scrolling (preserves original aspect ratio, no cropping/splitting)
 * - Supports Horizontal Manga scrolling / snap paging (RTL & LTR)
 * - Supports Auto Layout Detection based on comic image aspect ratios + reading direction
 * - Upgrades gallery thumbnail grids (e.g. #thumbnail-container .gallerythumb) into sequential full-res streams
 *   with format fallback and notifies window.mangaRescan() so translation works on the loaded full-res pages
 */
(function () {
    const STYLE_ID = "manga-smart-scroll-style";
    const ROOT_ID = "manga-smart-scroll-root";
    const CONTAINER_VERTICAL_CLASS = "manga-smart-container-vertical";
    const CONTAINER_HORIZONTAL_CLASS = "manga-smart-container-horizontal";
    const FORMAT_FALLBACKS = ["webp", "jpg", "png", "gif"];

    const state = window.__mangaSmartScrollState || {
        enabled: false,
        mode: "AUTO",          // "AUTO" | "VERTICAL" | "HORIZONTAL"
        readingDir: "AUTO",    // "AUTO" | "MANGA_RTL" | "WEBTOON_VERTICAL" | "COMIC_LTR"
        activeLayout: "NONE",  // "VERTICAL" | "HORIZONTAL_RTL" | "HORIZONTAL_LTR" | "NONE"
        streamEpoch: 0,
        hooksInstalled: false,
        lastUrl: location.href,
        pendingTimer: null,
        rescanTimer: null,
        observer: null
    };
    window.__mangaSmartScrollState = state;

    function injectStylesIfNeeded() {
        if (document.getElementById(STYLE_ID)) return;
        const style = document.createElement("style");
        style.id = STYLE_ID;
        style.textContent = `
            #${ROOT_ID}.layout-vertical {
                display: flex !important;
                flex-direction: column !important;
                align-items: center !important;
                gap: 6px !important;
                width: 100% !important;
                max-width: 100% !important;
                overflow-x: hidden !important;
                box-sizing: border-box !important;
                padding: 4px 0 24px 0 !important;
            }
            #${ROOT_ID}.layout-horizontal-ltr,
            #${ROOT_ID}.layout-horizontal-rtl {
                display: flex !important;
                flex-direction: row !important;
                flex-wrap: nowrap !important;
                overflow-x: auto !important;
                overflow-y: hidden !important;
                scroll-snap-type: x mandatory !important;
                align-items: center !important;
                width: 100% !important;
                height: calc(100vh - 16px) !important;
                gap: 0 !important;
                -webkit-overflow-scrolling: touch !important;
            }
            #${ROOT_ID}.layout-horizontal-rtl {
                direction: rtl !important;
            }
            #${ROOT_ID}.layout-horizontal-ltr {
                direction: ltr !important;
            }
            #${ROOT_ID} .manga-smart-slot {
                position: relative;
                display: flex;
                flex-direction: column;
                align-items: center;
                justify-content: center;
                background: #14161a;
            }
            #${ROOT_ID}.layout-vertical .manga-smart-slot {
                width: 100%;
                max-width: 960px;
                min-height: 180px;
            }
            #${ROOT_ID}.layout-horizontal-ltr .manga-smart-slot,
            #${ROOT_ID}.layout-horizontal-rtl .manga-smart-slot {
                flex: 0 0 100% !important;
                width: 100% !important;
                height: 100% !important;
                scroll-snap-align: center !important;
                direction: ltr;
            }
            #${ROOT_ID} .manga-smart-slot img {
                display: block !important;
                opacity: 0;
                transition: opacity 0.2s ease;
            }
            #${ROOT_ID}.layout-vertical .manga-smart-slot img.loaded {
                opacity: 1 !important;
                width: 100% !important;
                height: auto !important;
                max-height: none !important;
                object-fit: contain !important;
            }
            #${ROOT_ID}.layout-horizontal-ltr .manga-smart-slot img.loaded,
            #${ROOT_ID}.layout-horizontal-rtl .manga-smart-slot img.loaded {
                opacity: 1 !important;
                max-width: 100% !important;
                max-height: 100% !important;
                width: auto !important;
                height: auto !important;
                object-fit: contain !important;
            }
            #${ROOT_ID} .manga-smart-slot.done {
                min-height: 0 !important;
                background: transparent;
            }
            #${ROOT_ID} .manga-smart-badge {
                position: absolute;
                bottom: 8px;
                right: 10px;
                background: rgba(0, 0, 0, 0.65);
                color: #fff;
                font: 11px/1.2 monospace;
                padding: 3px 7px;
                border-radius: 4px;
                pointer-events: none;
                z-index: 2;
            }
            .${CONTAINER_VERTICAL_CLASS} {
                display: flex !important;
                flex-direction: column !important;
                align-items: center !important;
                overflow-y: visible !important;
            }
            .${CONTAINER_VERTICAL_CLASS} img,
            .${CONTAINER_VERTICAL_CLASS} canvas {
                width: 100% !important;
                max-width: 960px !important;
                height: auto !important;
                max-height: none !important;
                object-fit: contain !important;
                display: block !important;
            }
            .${CONTAINER_HORIZONTAL_CLASS} {
                display: flex !important;
                flex-direction: row !important;
                flex-wrap: nowrap !important;
                overflow-x: auto !important;
                overflow-y: hidden !important;
                scroll-snap-type: x mandatory !important;
                height: calc(100vh - 20px) !important;
                align-items: center !important;
                -webkit-overflow-scrolling: touch !important;
            }
            .${CONTAINER_HORIZONTAL_CLASS}[data-dir="rtl"] {
                direction: rtl !important;
            }
            .${CONTAINER_HORIZONTAL_CLASS}[data-dir="ltr"] {
                direction: ltr !important;
            }
            .${CONTAINER_HORIZONTAL_CLASS} > * {
                flex: 0 0 100% !important;
                width: 100% !important;
                height: 100% !important;
                scroll-snap-align: center !important;
                display: flex !important;
                align-items: center !important;
                justify-content: center !important;
            }
            .${CONTAINER_HORIZONTAL_CLASS} img,
            .${CONTAINER_HORIZONTAL_CLASS} canvas {
                max-width: 100% !important;
                max-height: 100% !important;
                width: auto !important;
                height: auto !important;
                object-fit: contain !important;
            }
        `;
        (document.head || document.documentElement).appendChild(style);
    }

    function resolveHorizontalDir() {
        return state.readingDir === "COMIC_LTR" ? "HORIZONTAL_LTR" : "HORIZONTAL_RTL";
    }

    function applyRootLayoutClass(rootEl, resolvedLayout) {
        rootEl.classList.remove("layout-vertical", "layout-horizontal-ltr", "layout-horizontal-rtl");
        if (resolvedLayout === "HORIZONTAL_RTL") {
            rootEl.classList.add("layout-horizontal-rtl");
        } else if (resolvedLayout === "HORIZONTAL_LTR") {
            rootEl.classList.add("layout-horizontal-ltr");
        } else {
            rootEl.classList.add("layout-vertical");
        }
    }

    function teardownSmartScroll() {
        state.streamEpoch = (state.streamEpoch || 0) + 1;
        const root = document.getElementById(ROOT_ID);
        if (root) {
            const thumbContainer = document.getElementById("thumbnail-container");
            if (thumbContainer) {
                thumbContainer.querySelectorAll(".thumbs, .thumb-container").forEach((el) => {
                    el.style.display = "";
                });
            }
            root.remove();
        }
        document.querySelectorAll("." + CONTAINER_VERTICAL_CLASS).forEach((el) => {
            el.classList.remove(CONTAINER_VERTICAL_CLASS);
        });
        document.querySelectorAll("." + CONTAINER_HORIZONTAL_CLASS).forEach((el) => {
            el.classList.remove(CONTAINER_HORIZONTAL_CLASS);
            el.removeAttribute("data-dir");
        });
        const styleEl = document.getElementById(STYLE_ID);
        if (styleEl) styleEl.remove();
        state.activeLayout = "NONE";
    }

    /**
     * Generic Gallery Thumbnail Stream (#thumbnail-container .gallerythumb pages)
     */
    function tryInitGalleryThumbnailStream() {
        const thumbContainer = document.getElementById("thumbnail-container");
        const galleryThumbs = document.getElementsByClassName("gallerythumb");
        if (!thumbContainer || !galleryThumbs || galleryThumbs.length === 0) return false;

        const targetLayout = state.mode === "HORIZONTAL" ? resolveHorizontalDir() : "VERTICAL";
        state.activeLayout = targetLayout;

        const existingRoot = document.getElementById(ROOT_ID);
        if (existingRoot) {
            applyRootLayoutClass(existingRoot, targetLayout);
            return true;
        }

        const formats = [];
        let mid = null;
        let cdnHost = "";

        for (const a of galleryThumbs) {
            const img = a.querySelector("img");
            if (!img) continue;
            const rawSrc = img.getAttribute("data-src") || img.src || "";
            if (!rawSrc || rawSrc.startsWith("data:")) continue;
            let candidateSrc = rawSrc;
            try {
                candidateSrc = new URL(rawSrc, window.location.href).href;
            } catch (e) {}
            const s = candidateSrc.split("/");
            if (s.length < 6) continue;
            if (s[2]) cdnHost = s[2].startsWith("t") ? ("i" + s[2].substring(1)) : s[2];
            mid = s[4];
            formats.push((s[5].split(".").pop() || "jpg").split("?")[0]);
        }

        if (!mid || !cdnHost || formats.length === 0) return false;

        injectStylesIfNeeded();
        thumbContainer.querySelectorAll(".thumbs, .thumb-container").forEach((el) => {
            el.style.display = "none";
        });

        const root = document.createElement("div");
        root.id = ROOT_ID;
        applyRootLayoutClass(root, targetLayout);
        thumbContainer.appendChild(root);

        const slots = [];
        for (let i = 0; i < formats.length; i++) {
            const slot = document.createElement("div");
            slot.className = "manga-smart-slot";
            slot.dataset.src = "https://" + cdnHost + "/galleries/" + mid + "/" + (i + 1) + "." + formats[i];
            slot.dataset.index = String(i);

            const badge = document.createElement("span");
            badge.className = "manga-smart-badge";
            badge.textContent = (i + 1) + " / " + formats.length;
            slot.appendChild(badge);

            root.appendChild(slot);
            slots.push(slot);
        }

        const myEpoch = (state.streamEpoch = (state.streamEpoch || 0) + 1);
        const targetPageUrl = location.href.replace(/#(?!\/).*$/, "");

        function triggerNextSlot(slot, nextIndex) {
            if (!slot || slot.dataset.nextTriggered === "1") return;
            slot.dataset.nextTriggered = "1";
            loadSlot(nextIndex, 0);
        }

        function loadSlot(index, retries) {
            if (!state.enabled || myEpoch !== state.streamEpoch || location.href.replace(/#(?!\/).*$/, "") !== targetPageUrl) return;
            if (!document.getElementById(ROOT_ID) || index >= slots.length) return;
            const slot = slots[index];
            if (!slot) return;

            // Strict one-shot guard per slot: never spawn duplicate <img> nodes if already loaded/translated/failed
            if (slot.dataset.slotLoaded === "1" || slot.dataset.slotFailed === "1" || slot.querySelector("img.loaded")) {
                triggerNextSlot(slot, index + 1);
                return;
            }
            if (retries === 0 && slot.dataset.loadStarted === "1") {
                return;
            }
            slot.dataset.loadStarted = "1";

            const baseUrl = slot.dataset.src.replace(/\.[^.]+$/, "");
            const originalExt = slot.dataset.src.split(".").pop();
            const tryOrder = [originalExt, ...FORMAT_FALLBACKS.filter((f) => f !== originalExt)];
            const attemptUrl = baseUrl + "." + tryOrder[retries % tryOrder.length];

            const img = new Image();

            img.onload = function () {
                img.onload = null;
                img.onerror = null;
                if (!document.getElementById(ROOT_ID) || myEpoch !== state.streamEpoch) return;
                if (img.dataset.mangaTranslated === "1" || (img.src && img.src.indexOf("data:") === 0)) {
                    triggerNextSlot(slot, index + 1);
                    return;
                }
                if (slot.dataset.slotLoaded === "1") {
                    triggerNextSlot(slot, index + 1);
                    return;
                }
                slot.dataset.slotLoaded = "1";
                const badge = slot.querySelector(".manga-smart-badge");
                if (badge) badge.remove();
                // Clean up any stray untranslated duplicate images inside this slot
                slot.querySelectorAll("img").forEach((existingImg) => {
                    if (existingImg !== img && existingImg.dataset.mangaTranslated !== "1") {
                        existingImg.remove();
                    }
                });
                slot.appendChild(img);
                img.classList.add("loaded");
                slot.classList.add("done");
                if (window.mangaRescan) {
                    clearTimeout(state.rescanTimer);
                    state.rescanTimer = setTimeout(() => {
                        if (window.mangaRescan) window.mangaRescan();
                    }, 120);
                }
                triggerNextSlot(slot, index + 1);
            };

            img.onerror = function () {
                img.onload = null;
                img.onerror = null;
                if (myEpoch !== state.streamEpoch) return;
                if (img.dataset.mangaTranslated === "1" || slot.dataset.slotLoaded === "1") {
                    triggerNextSlot(slot, index + 1);
                    return;
                }
                const totalTries = FORMAT_FALLBACKS.length * 3;
                if (retries < totalTries) {
                    setTimeout(function () { loadSlot(index, retries + 1); }, 1000);
                } else {
                    slot.dataset.slotFailed = "1";
                    slot.style.background = "#2a0a0a";
                    slot.style.minHeight = "64px";
                    const badge = slot.querySelector(".manga-smart-badge");
                    if (badge) badge.textContent = "Page " + (index + 1) + " failed to load";
                    slot.classList.add("done");
                    triggerNextSlot(slot, index + 1);
                }
            };

            img.src = attemptUrl;
        }

        loadSlot(0, 0);
        return true;
    }

    /**
     * Generic Multi-Image Comic / Webtoon Strip Layout Enhancer
     */
    function applyContainerSmartLayout() {
        const comicImgs = Array.from(document.querySelectorAll("img")).filter((img) => {
            const w = img.naturalWidth || img.clientWidth || 0;
            const h = img.naturalHeight || img.clientHeight || 0;
            return w >= 240 && h >= 260;
        });
        if (comicImgs.length < 2) {
            state.activeLayout = "NONE";
            return;
        }

        // Find closest common parent holding the comic image stream
        const parentCounts = new Map();
        comicImgs.forEach((img) => {
            const p = img.parentElement;
            if (!p) return;
            // Climb one level if images are wrapped individually in per-page divs/links
            const holder = (p.children.length === 1 && p.parentElement && p.parentElement !== document.body)
                ? p.parentElement
                : p;
            parentCounts.set(holder, (parentCounts.get(holder) || 0) + 1);
        });

        let bestContainer = null;
        let bestCount = 0;
        parentCounts.forEach((cnt, el) => {
            if (cnt > bestCount) {
                bestCount = cnt;
                bestContainer = el;
            }
        });
        if (!bestContainer || bestCount < 2 || bestContainer === document.body || bestContainer === document.documentElement) {
            return;
        }

        // Auto-detect comic aspect ratio across loaded panels
        let aspectSum = 0;
        let measured = 0;
        comicImgs.forEach((img) => {
            const w = img.naturalWidth || img.clientWidth;
            const h = img.naturalHeight || img.clientHeight;
            if (w > 0 && h > 0) {
                aspectSum += (h / w);
                measured++;
            }
        });
        const avgAspect = measured > 0 ? (aspectSum / measured) : 1.5;

        let resolvedLayout;
        if (state.mode === "VERTICAL") {
            resolvedLayout = "VERTICAL";
        } else if (state.mode === "HORIZONTAL") {
            resolvedLayout = resolveHorizontalDir();
        } else {
            // AUTO: tall vertical webtoon strips -> Vertical Continuous; traditional page aspect with explicit RTL/LTR -> Horizontal
            const wantsHorizontalAuto = (avgAspect < 1.65) && (state.readingDir === "MANGA_RTL" || state.readingDir === "COMIC_LTR");
            resolvedLayout = wantsHorizontalAuto ? resolveHorizontalDir() : "VERTICAL";
        }

        injectStylesIfNeeded();
        bestContainer.classList.remove(CONTAINER_VERTICAL_CLASS, CONTAINER_HORIZONTAL_CLASS);
        bestContainer.removeAttribute("data-dir");

        if (resolvedLayout === "VERTICAL") {
            bestContainer.classList.add(CONTAINER_VERTICAL_CLASS);
        } else {
            bestContainer.classList.add(CONTAINER_HORIZONTAL_CLASS);
            bestContainer.setAttribute("data-dir", resolvedLayout === "HORIZONTAL_RTL" ? "rtl" : "ltr");
        }
        state.activeLayout = resolvedLayout;
    }

    function runPass() {
        if (!state.enabled) {
            teardownSmartScroll();
            return;
        }
        const handledGallery = tryInitGalleryThumbnailStream();
        if (!handledGallery) {
            applyContainerSmartLayout();
        }
    }

    function scheduleRun(delayMs) {
        clearTimeout(state.pendingTimer);
        state.pendingTimer = setTimeout(runPass, delayMs || 350);
    }

    function installWatchersOnce() {
        if (state.hooksInstalled) return;
        state.hooksInstalled = true;

        function handleSpaUrlTransition() {
            if (location.href !== state.lastUrl) {
                state.lastUrl = location.href;
                teardownSmartScroll();
                if (window.mangaResetChapterSession && (!window.__mangaBridgeState || !window.__mangaBridgeState.hooksInstalled)) {
                    window.mangaResetChapterSession(location.href);
                }
                if (state.enabled) scheduleRun(500);
            }
        }

        const origPush = history.pushState;
        const origReplace = history.replaceState;
        history.pushState = function () {
            origPush.apply(this, arguments);
            setTimeout(handleSpaUrlTransition, 0);
        };
        history.replaceState = function () {
            origReplace.apply(this, arguments);
            setTimeout(handleSpaUrlTransition, 0);
        };
        window.addEventListener("popstate", () => {
            setTimeout(handleSpaUrlTransition, 0);
        });

        const obs = new MutationObserver(() => {
            if (!state.enabled) return;
            if (document.getElementById("thumbnail-container") &&
                !document.getElementById(ROOT_ID) &&
                document.getElementsByClassName("gallerythumb").length > 0) {
                scheduleRun(300);
            }
        });
        if (document.body) {
            obs.observe(document.body, { childList: true, subtree: true });
        }
        state.observer = obs;
    }

    window.mangaApplySmartScroll = function (enabled, mode, readingDir) {
        state.enabled = !!enabled;
        state.mode = mode || "AUTO";
        state.readingDir = readingDir || "AUTO";
        installWatchersOnce();
        if (!state.enabled) {
            teardownSmartScroll();
        } else {
            runPass();
        }
        return state.activeLayout;
    };

    window.mangaGetSmartScrollStatus = function () {
        return JSON.stringify({
            enabled: state.enabled,
            mode: state.mode,
            activeLayout: state.activeLayout
        });
    };
})();
