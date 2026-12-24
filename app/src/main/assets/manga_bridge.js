/**
 * Manga & Webtoon In-Reader Bridge Script
 * - Isolates image collection strictly per active comic/chapter URL and monotonic chapter epoch
 * - Excludes site chrome, headers, footers, avatars, sidebars, ads, related/recommended cards, and hidden nodes
 * - Collects and ranks full-resolution vs thumbnail candidates (lazy attributes, srcset, <picture>, wrapping <a>)
 * - Emits full chapter snapshots in deterministic DOM reading order so stale/previous-comic images never leak
 */
(function () {
    const MIN_COMIC_WIDTH = 280;
    const MIN_COMIC_HEIGHT = 320;
    const MIN_WIDE_STRIP_WIDTH = 540;
    const MIN_WIDE_STRIP_HEIGHT = 220;

    const THUMBNAIL_PATTERN = /(\/thumbs?\/|\/thumbnail\/|_thumb|-thumb|thumbnail|preview|\/small\/|\/mini\/|\/covers?\/|cover[_-]?thumb|[_-]s\.(jpe?g|png|webp)|-(\d{2,3})x(\d{2,3})\.(jpe?g|png|webp)|([?&](w|width|max-w|resize|size)=([12]?\d\d|3[0-9]\d)\b))/i;
    const HIGHRES_PATTERN = /(\/orig(inal)?s?\/|\/full\/|\/raw\/|\/high\/|[_-]orig|highres|quality=100|w=(1\d{3}|[2-9]\d{2,}))/i;
    const PLACEHOLDER_PATTERN = /(^data:image\/gif;base64,R0lGOD|loading|spinner|placeholder|blank\.(png|gif|webp)|1x1\.|spacer\.|empty\.|no-image|no_image|avatar|user[-_]icon|favicon|logo\.(png|svg|jpg|webp)|badge\.|sprite\.)/i;
    const IMAGE_EXT_PATTERN = /\.(jpe?g|png|webp|avif|bmp)(\?.*)?$/i;

    const READER_CONTAINER_SELECTOR = [
        "#manga-smart-scroll-root",
        "#image-container",
        "#readerarea",
        ".reader-area",
        ".reading-content",
        ".chapter-content",
        ".container-chapter-reader",
        ".vung-doc",
        ".viewer-cnt",
        ".reader-images",
        ".comic-pages",
        ".chapter-images",
        ".page-break",
        "[data-chapter-images]"
    ].join(", ");

    const EXPLICIT_PAGE_IMG_SELECTOR = [
        "img.wp-manga-chapter-img",
        "img.chapter-img",
        "img.comic-page",
        "img.reader-page",
        "img.ts-main-image",
        "img.page-img"
    ].join(", ");

    const EXCLUDED_ZONE_SELECTOR = [
        "header",
        "nav",
        "footer",
        "aside",
        "[role='banner']",
        "[role='navigation']",
        "[role='complementary']",
        "[role='contentinfo']",
        "#header",
        "#footer",
        "#sidebar",
        "#comments",
        "#related-container",
        ".header",
        ".navbar",
        ".footer",
        ".sidebar",
        ".comments",
        ".comment-list",
        ".comment",
        ".related",
        ".related-series",
        ".related-manga",
        ".recommendations",
        ".recommended",
        ".similar",
        ".popular",
        ".trending",
        ".social",
        ".share",
        ".avatar",
        ".user-avatar",
        ".profile",
        ".logo",
        ".ad-banner",
        ".ad-container",
        ".ad-wrapper",
        ".ad-overlay",
        ".adsbox",
        ".popup-overlay",
        ".floating-ad",
        ".sticky-ad",
        "[class*='sponsor']",
        "[id*='google_ads']",
        "[id*='div-gpt-ad']",
        "ins.adsbygoogle"
    ].join(", ");

    const THUMB_GRID_SELECTOR = [
        ".gallery",
        ".gallerythumb",
        ".thumbs",
        ".thumb-container",
        ".index-container",
        ".manga-list",
        ".comic-list",
        ".listupd",
        ".bsx",
        ".utao",
        ".page-listing-item",
        ".card-list",
        ".grid-items"
    ].join(", ");

    function chapterLocation(url) {
        return url.replace(/#(?!\/).*$/, "");
    }

    function normalizeChapterUrl(rawUrl) {
        if (!rawUrl) return "";
        try {
            const u = new URL(rawUrl, window.location.href);
            const dropParams = ["utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "fbclid", "gclid", "mc_cid", "mc_eid"];
            dropParams.forEach((p) => u.searchParams.delete(p));
            const keepHash = u.hash && u.hash.startsWith("#/") ? u.hash : "";
            const path = u.pathname.replace(/\/+$/, "") || "";
            const query = u.search ? u.search : "";
            return u.origin + path + query + keepHash;
        } catch (e) {
            return chapterLocation(rawUrl).replace(/\/+$/, "");
        }
    }

    const bridgeState = window.__mangaBridgeState || {
        hooksInstalled: false,
        chapterUrl: normalizeChapterUrl(window.location.href),
        rawPageUrl: chapterLocation(window.location.href || ""),
        chapterEpoch: 1,
        imageCounter: 0,
        lastEmitSignature: "",
        trackedImages: new Map()
    };
    window.__mangaBridgeState = bridgeState;

    function clearDomMarkers() {
        document.querySelectorAll("[data-manga-id]").forEach((el) => {
            delete el.dataset.mangaId;
            delete el.dataset.mangaLastBestSrc;
            delete el.dataset.mangaLastArea;
            delete el.dataset.mangaLastSig;
            delete el.dataset.originalSrc;
            delete el.dataset.mangaTranslated;
            delete el.dataset.translatedUri;
        });
    }

    function emitSnapshot(images, isReset) {
        if (!window.AndroidMangaBridge) return;
        const payload = {
            epoch: bridgeState.chapterEpoch,
            pageUrl: bridgeState.rawPageUrl,
            reset: !!isReset,
            images: images
        };
        const jsonStr = JSON.stringify(payload);
        const bridge = window.AndroidMangaBridge;
        const chunkSize = 512000;
        if (jsonStr.length > 8000000 && typeof bridge.onSnapshotTooLarge === "function") {
            bridge.onSnapshotTooLarge();
        } else if (jsonStr.length > chunkSize && typeof bridge.onSnapshotChunk === "function") {
            const count = Math.ceil(jsonStr.length / chunkSize);
            for (let i = 0; i < count; i++) {
                bridge.onSnapshotChunk(i, count, jsonStr.slice(i * chunkSize, (i + 1) * chunkSize));
            }
        } else if (typeof bridge.onChapterSnapshot === "function") {
            window.AndroidMangaBridge.onChapterSnapshot(jsonStr);
        } else if (!isReset && images.length > 0 && typeof window.AndroidMangaBridge.onImagesDetected === "function") {
            window.AndroidMangaBridge.onImagesDetected(JSON.stringify(images));
        }
    }

    window.mangaResetChapterSession = function (nextRawUrl) {
        const effectiveRaw = chapterLocation(nextRawUrl || window.location.href || "");
        bridgeState.chapterEpoch += 1;
        bridgeState.chapterUrl = normalizeChapterUrl(effectiveRaw);
        bridgeState.rawPageUrl = effectiveRaw;
        bridgeState.lastEmitSignature = "";
        bridgeState.trackedImages.clear();
        clearDomMarkers();
        emitSnapshot([], true);
        return bridgeState.chapterEpoch;
    };

    function syncChapterUrlIfChanged() {
        const normNow = normalizeChapterUrl(window.location.href);
        if (normNow && normNow !== bridgeState.chapterUrl) {
            window.mangaResetChapterSession(window.location.href);
            return true;
        }
        bridgeState.rawPageUrl = chapterLocation(window.location.href || "");
        return false;
    }

    function toAbsoluteUrl(rawUrl) {
        if (!rawUrl) return "";
        const trimmed = rawUrl.trim();
        if (!trimmed || trimmed.startsWith("javascript:")) return "";
        if (trimmed.startsWith("data:") || trimmed.startsWith("blob:")) return trimmed;
        try {
            return new URL(trimmed, window.location.href).href;
        } catch (e) {
            return trimmed;
        }
    }

    function parseSrcsetEntries(srcset) {
        if (!srcset) return [];
        return srcset.split(",")
            .map(s => s.trim())
            .filter(Boolean)
            .map(entry => {
                const parts = entry.split(/\s+/);
                const url = toAbsoluteUrl(parts[0] || "");
                const descriptor = parts[1] || "1x";
                const weight = descriptor.endsWith("w")
                    ? (parseInt(descriptor, 10) || 1)
                    : ((parseFloat(descriptor) || 1) * 1000);
                return { url, weight };
            })
            .filter(c => c.url.length > 0 && !PLACEHOLDER_PATTERN.test(c.url))
            .sort((a, b) => b.weight - a.weight);
    }

    function scoreUrlQuality(url, weightHint) {
        if (!url || PLACEHOLDER_PATTERN.test(url)) return -9999;
        let score = weightHint || 0;
        if (HIGHRES_PATTERN.test(url)) score += 600;
        if (THUMBNAIL_PATTERN.test(url)) score -= 650;
        if (url.startsWith("https://")) score += 20;
        if (url.startsWith("data:image/svg")) score -= 300;
        return score;
    }

    function collectCandidates(img) {
        const seen = new Map();
        function addCandidate(raw, bonus) {
            const abs = toAbsoluteUrl(raw);
            if (!abs || PLACEHOLDER_PATTERN.test(abs)) return;
            const prev = seen.get(abs);
            const score = scoreUrlQuality(abs, bonus);
            if (prev === undefined || score > prev) {
                seen.set(abs, score);
            }
        }

        const fullAttrs = [
            ["data-full-src", 920],
            ["data-full", 920],
            ["data-fullsrc", 920],
            ["data-full-url", 900],
            ["data-orig-file", 880],
            ["data-original", 860],
            ["data-raw-src", 850],
            ["data-highres", 840],
            ["data-zoom-image", 820],
            ["data-large-file", 800],
            ["data-src", 720],
            ["data-lazy-src", 710],
            ["data-url", 660],
            ["data-cfsrc", 620],
            ["data-echo", 620]
        ];
        for (const [attr, bonus] of fullAttrs) {
            const val = img.getAttribute(attr);
            if (val) addCandidate(val, bonus);
        }

        const srcsetLists = [
            img.getAttribute("data-srcset"),
            img.getAttribute("srcset")
        ];
        if (img.parentElement && img.parentElement.tagName === "PICTURE") {
            img.parentElement.querySelectorAll("source").forEach((s) => {
                srcsetLists.push(s.getAttribute("data-srcset"));
                srcsetLists.push(s.getAttribute("srcset"));
            });
        }
        for (const list of srcsetLists) {
            const entries = parseSrcsetEntries(list);
            entries.forEach((entry, idx) => {
                addCandidate(entry.url, Math.max(200, 860 - idx * 80));
            });
        }

        const parentLink = img.closest ? img.closest("a[href]") : null;
        if (parentLink) {
            const href = parentLink.getAttribute("href") || "";
            const absHref = toAbsoluteUrl(href);
            if (IMAGE_EXT_PATTERN.test(absHref) && !THUMBNAIL_PATTERN.test(absHref)) {
                addCandidate(absHref, 960);
            }
        }

        const natW = img.naturalWidth || 0;
        const natH = img.naturalHeight || 0;
        const liveBonus = (natW >= 700 || natH >= 900) ? 760 : 400;
        if (img.currentSrc) addCandidate(img.currentSrc, liveBonus);
        if (img.src) addCandidate(img.src, liveBonus - 10);

        return Array.from(seen.entries())
            .sort((a, b) => b[1] - a[1])
            .map(entry => entry[0]);
    }

    function isLikelyPlaceholderSrc(src) {
        if (!src) return true;
        return PLACEHOLDER_PATTERN.test(src);
    }

    function isElementVisibleInDom(el) {
        let cur = el;
        let hops = 0;
        while (cur && cur !== document.documentElement && hops < 12) {
            const st = window.getComputedStyle(cur);
            if (!st || st.display === "none" || st.visibility === "hidden") {
                return false;
            }
            if (parseFloat(st.opacity) === 0 && !cur.classList.contains("lazyload") && !cur.getAttribute("data-src")) {
                return false;
            }
            cur = cur.parentElement;
            hops++;
        }
        return true;
    }

    function isInExcludedZone(el, smartRoot) {
        if (smartRoot && smartRoot.contains(el)) return false;
        const readerAncestor = el.closest ? el.closest(READER_CONTAINER_SELECTOR) : null;
        const excludedAncestor = el.closest ? el.closest(EXCLUDED_ZONE_SELECTOR) : null;
        if (excludedAncestor) {
            // Allow if the excluded node is merely an outer wrapper of an explicit reader container
            if (!readerAncestor || !excludedAncestor.contains(readerAncestor)) {
                return true;
            }
        }
        const clsId = ((el.className || "") + " " + (el.id || "") + " " + (el.alt || "")).toLowerCase();
        if (/\b(avatar|logo|favicon|banner|promo|sponsor|adsense|ad-img|icon|badge|emoji)\b/.test(clsId)) {
            return true;
        }
        return false;
    }

    function hasFullResLazyAttr(img) {
        return !!(
            img.getAttribute("data-full-src") ||
            img.getAttribute("data-full") ||
            img.getAttribute("data-original") ||
            img.getAttribute("data-raw-src") ||
            img.getAttribute("data-highres") ||
            img.getAttribute("data-src") ||
            img.getAttribute("data-srcset")
        );
    }

    function evaluateComicCandidate(img, smartRoot, hasExplicitReader) {
        if (isInExcludedZone(img, smartRoot)) return null;

        if (smartRoot) {
            if (!smartRoot.contains(img) || !img.classList.contains("loaded")) {
                return null;
            }
        }

        const inReader = !!(
            (smartRoot && smartRoot.contains(img)) ||
            (img.closest && img.closest(READER_CONTAINER_SELECTOR)) ||
            (img.matches && img.matches(EXPLICIT_PAGE_IMG_SELECTOR))
        );
        if (hasExplicitReader && !inReader) {
            const wCheck = img.naturalWidth || Math.round(img.getBoundingClientRect().width) || 0;
            const hCheck = img.naturalHeight || Math.round(img.getBoundingClientRect().height) || 0;
            if (wCheck < 580 || hCheck < 580) {
                return null;
            }
        }

        const candidates = collectCandidates(img);
        const bestSrc = candidates[0] || "";
        if (!bestSrc || isLikelyPlaceholderSrc(bestSrc)) return null;
        if (!isElementVisibleInDom(img)) return null;

        // If the image isn't done loading and has no lazy full-res URL yet, attach load hook cleanly
        const hasLazy = hasFullResLazyAttr(img);
        if (!img.complete && !hasLazy) {
            if (!img.dataset.mangaLoadHooked) {
                img.dataset.mangaLoadHooked = "1";
                img.addEventListener("load", () => scanImages(false), { once: true });
            }
            return null;
        }

        const rect = img.getBoundingClientRect();
        const attrW = parseInt(img.getAttribute("width") || "0", 10) || 0;
        const attrH = parseInt(img.getAttribute("height") || "0", 10) || 0;
        const naturalW = img.naturalWidth || 0;
        const naturalH = img.naturalHeight || 0;
        const renderedW = Math.round(rect.width) || 0;
        const renderedH = Math.round(rect.height) || 0;
        const effW = naturalW || renderedW || attrW;
        const effH = naturalH || renderedH || attrH;

        const thumbGrid = img.closest ? img.closest(THUMB_GRID_SELECTOR) : null;
        if (thumbGrid && (!smartRoot || !smartRoot.contains(img))) {
            // Inside browse/cover/preview thumbnail grid: only allow if genuinely full-res decoded
            if (naturalW < 620 || (renderedW > 0 && renderedW < 260)) {
                return null;
            }
        }

        // Reject browse cards wrapped in HTML links displaying small grid tiles on screen
        const parentLink = img.closest ? img.closest("a[href]") : null;
        if (parentLink && !inReader) {
            const href = toAbsoluteUrl(parentLink.getAttribute("href") || "");
            const linksToImage = IMAGE_EXT_PATTERN.test(href);
            if (!linksToImage && renderedW > 0 && renderedW < 240 && naturalW < 620) {
                return null;
            }
        }

        const srcIsThumb = THUMBNAIL_PATTERN.test(bestSrc);
        if (srcIsThumb && naturalW < 600 && !inReader) {
            return null;
        }

        if (effW === 0 && effH === 0) {
            if (!(hasLazy && inReader)) return null;
        } else {
            // Reject wide horizontal ad/nav banners
            if (effW > 0 && effH > 0 && (effW / effH) > 3.2 && effH < 300) {
                return null;
            }
            const meetsStandard = effW >= MIN_COMIC_WIDTH && effH >= MIN_COMIC_HEIGHT;
            const meetsWideStrip = effW >= MIN_WIDE_STRIP_WIDTH && effH >= MIN_WIDE_STRIP_HEIGHT;
            if (!meetsStandard && !meetsWideStrip) {
                if (!(hasLazy && inReader && !srcIsThumb)) return null;
            }
            if (naturalW > 0 && naturalW < 280 && !(inReader && !srcIsThumb)) {
                return null;
            }
        }

        const hasLowResLive = naturalW > 0 && naturalW < 450 && candidates.length > 1;
        const likelyThumb = srcIsThumb || (effW > 0 && effW < 360 && effH < 360) || hasLowResLive;

        // Skip unresolved thumbnails when we don't even have a real high-res candidate URL
        if (likelyThumb && naturalW > 0 && naturalW < 420 && THUMBNAIL_PATTERN.test(bestSrc)) {
            return null;
        }

        return {
            el: img,
            isCanvas: false,
            bestSrc: bestSrc,
            candidates: candidates,
            width: effW || 800,
            height: effH || 1200,
            naturalW: naturalW,
            renderedW: renderedW,
            rect: rect,
            inReader: inReader,
            alt: (img.alt || "").slice(0, 64),
            isLikelyThumbnail: likelyThumb
        };
    }

    function evaluateCanvasCandidate(canvasEl, smartRoot) {
        if (isInExcludedZone(canvasEl, smartRoot)) return null;
        if (smartRoot && !smartRoot.contains(canvasEl)) return null;

        const rect = canvasEl.getBoundingClientRect();
        const w = canvasEl.width || Math.round(rect.width);
        const h = canvasEl.height || Math.round(rect.height);
        if (w < 300 || h < 420) return null;
        if (!isElementVisibleInDom(canvasEl)) return null;

        let dataUrl = "";
        if (canvasEl.dataset.mangaTranslated === "1" && canvasEl.dataset.originalSrc) {
            dataUrl = canvasEl.dataset.originalSrc;
        } else {
            try {
                dataUrl = canvasEl.toDataURL("image/png");
            } catch (e) {
                return null;
            }
        }
        if (!dataUrl || dataUrl.length < 256) return null;

        return {
            el: canvasEl,
            isCanvas: true,
            bestSrc: dataUrl,
            candidates: [],
            width: w,
            height: h,
            naturalW: w,
            renderedW: Math.round(rect.width) || w,
            rect: rect,
            inReader: true,
            alt: "Canvas comic page",
            isLikelyThumbnail: false
        };
    }

    function rasterizeImageToPng(img, src) {
        try {
            const w = img.naturalWidth || img.clientWidth || 800;
            const h = img.naturalHeight || img.clientHeight || 1200;
            if (!w || !h) return src;
            const canvas = document.createElement("canvas");
            canvas.width = w;
            canvas.height = h;
            const ctx = canvas.getContext("2d");
            ctx.drawImage(img, 0, 0, w, h);
            return canvas.toDataURL("image/png");
        } catch (e) {
            return src;
        }
    }

    function compareDomReadingOrder(a, b) {
        if (a.el === b.el) return 0;
        try {
            const rel = a.el.compareDocumentPosition(b.el);
            if (rel & Node.DOCUMENT_POSITION_FOLLOWING) return -1;
            if (rel & Node.DOCUMENT_POSITION_PRECEDING) return 1;
        } catch (e) {}
        return (a.rect.top + window.scrollY) - (b.rect.top + window.scrollY);
    }

    function scanImages(forceEmit) {
        syncChapterUrlIfChanged();

        const smartRoot = document.getElementById("manga-smart-scroll-root");
        const hasExplicitReader = !!(smartRoot || document.querySelector(READER_CONTAINER_SELECTOR + ", " + EXPLICIT_PAGE_IMG_SELECTOR));

        const rawItems = [];
        const imgs = smartRoot ? smartRoot.querySelectorAll("img.loaded") : document.querySelectorAll("img");
        imgs.forEach((img) => {
            const alreadyTranslated = img.dataset.mangaTranslated === "1" && img.dataset.translatedUri && img.src === img.dataset.translatedUri;
            if (alreadyTranslated && img.dataset.mangaId && img.dataset.originalSrc) {
                const rect = img.getBoundingClientRect();
                const orig = img.dataset.originalSrc;
                const w = img.naturalWidth || Math.round(rect.width) || 800;
                const h = img.naturalHeight || Math.round(rect.height) || 1200;
                rawItems.push({
                    el: img,
                    isCanvas: false,
                    bestSrc: orig,
                    candidates: [orig],
                    width: w,
                    height: h,
                    naturalW: w,
                    renderedW: Math.round(rect.width) || w,
                    rect: rect,
                    inReader: true,
                    alt: (img.alt || "").slice(0, 64),
                    isLikelyThumbnail: false,
                    preserveTranslated: true
                });
                return;
            }
            const cand = evaluateComicCandidate(img, smartRoot, hasExplicitReader);
            if (cand) rawItems.push(cand);
        });

        const canvases = smartRoot ? smartRoot.querySelectorAll("canvas") : document.querySelectorAll("canvas");
        canvases.forEach((canvasEl) => {
            const cand = evaluateCanvasCandidate(canvasEl, smartRoot);
            if (cand) rawItems.push(cand);
        });

        // Dominant stream purity pass: if >= 2 genuine full-res comic pages exist, drop small stray non-reader items
        const largePageCount = rawItems.filter((it) => it.naturalW >= 580 && it.height >= 580).length;
        const purified = rawItems.filter((it) => {
            if (it.preserveTranslated) return true;
            if (largePageCount >= 2 && !it.inReader && (it.naturalW > 0 && it.naturalW < 450)) {
                return false;
            }
            return true;
        });

        // Sort strictly by canonical DOM reading order (Page 1..N)
        purified.sort(compareDomReadingOrder);

        // Rebuild active trackedImages map from only elements still present in this chapter DOM
        const nextTracked = new Map();
        const snapshotItems = [];
        const sigParts = [];

        purified.forEach((item, index) => {
            const el = item.el;
            let id = el.dataset.mangaId;
            if (!id) {
                id = (item.isCanvas ? "manga_canvas_" : "manga_img_") + bridgeState.chapterEpoch + "_" + (++bridgeState.imageCounter);
                el.dataset.mangaId = id;
            }

            const transferableSrc = (!item.isCanvas && item.bestSrc.startsWith("data:image/svg"))
                ? rasterizeImageToPng(el, item.bestSrc)
                : item.bestSrc;

            if (!item.preserveTranslated) {
                el.dataset.originalSrc = item.bestSrc;
                el.dataset.mangaTransferableSrc = transferableSrc;
                el.dataset.mangaLastBestSrc = item.bestSrc;
                el.dataset.mangaLastArea = String(item.width * item.height);
            }
            nextTracked.set(id, el);

            const pageY = Math.round(item.rect.top + window.scrollY);
            snapshotItems.push({
                id: id,
                src: transferableSrc,
                candidates: item.candidates.filter(url => !url.startsWith("data:")).slice(0, 6),
                pageUrl: bridgeState.rawPageUrl,
                width: item.width,
                height: item.height,
                pageY: pageY,
                orderIndex: index,
                pageEpoch: bridgeState.chapterEpoch,
                alt: item.alt,
                isLikelyThumbnail: item.isLikelyThumbnail
            });
            sigParts.push(id + "|" + item.bestSrc + "|" + item.width + "x" + item.height + "|" + index);
        });

        bridgeState.trackedImages = nextTracked;

        const nextSignature = bridgeState.chapterEpoch + "#" + bridgeState.chapterUrl + "#" + sigParts.join(";");
        if (forceEmit || nextSignature !== bridgeState.lastEmitSignature) {
            bridgeState.lastEmitSignature = nextSignature;
            emitSnapshot(snapshotItems, false);
        }
    }

    function findTargetImageElement(id, fallbackOriginalSrc) {
        let img = bridgeState.trackedImages.get(id) || document.querySelector('[data-manga-id="' + id + '"]');
        if (img && document.contains(img)) return img;

        if (fallbackOriginalSrc) {
            const imgs = document.querySelectorAll("img");
            for (const candidate of imgs) {
                if (
                    candidate.dataset.originalSrc === fallbackOriginalSrc ||
                    candidate.dataset.mangaTransferableSrc === fallbackOriginalSrc ||
                    candidate.dataset.mangaLastBestSrc === fallbackOriginalSrc ||
                    candidate.src === fallbackOriginalSrc ||
                    candidate.currentSrc === fallbackOriginalSrc
                ) {
                    candidate.dataset.mangaId = id;
                    candidate.dataset.originalSrc = fallbackOriginalSrc;
                    bridgeState.trackedImages.set(id, candidate);
                    return candidate;
                }
                const cands = collectCandidates(candidate);
                if (cands.indexOf(fallbackOriginalSrc) !== -1) {
                    candidate.dataset.mangaId = id;
                    candidate.dataset.originalSrc = fallbackOriginalSrc;
                    bridgeState.trackedImages.set(id, candidate);
                    return candidate;
                }
            }
        }
        return null;
    }

    window.mangaRescan = function () {
        scanImages(true);
        return bridgeState.trackedImages.size;
    };

    window.mangaGetViewportImageId = function () {
        const vh = window.innerHeight || 800;
        let bestId = null;
        let bestVisible = -1;
        bridgeState.trackedImages.forEach((img, id) => {
            if (!document.contains(img)) return;
            const r = img.getBoundingClientRect();
            const vis = Math.max(0, Math.min(r.bottom, vh) - Math.max(r.top, 0));
            if (vis > bestVisible) {
                bestVisible = vis;
                bestId = id;
            }
        });
        return bestId;
    };

    window.mangaReplaceImage = function (id, translatedDataUri, fallbackOriginalSrc) {
        const el = findTargetImageElement(id, fallbackOriginalSrc);
        if (!el) {
            return "NOT_FOUND";
        }
        if (el.tagName === "CANVAS" || el.dataset.mangaIsCanvas === "1") {
            try {
                if (!el.dataset.originalSrc) {
                    el.dataset.originalSrc = el.toDataURL("image/png");
                }
                el.dataset.translatedUri = translatedDataUri;
                el.dataset.mangaTranslated = "1";
                const ctx = el.getContext("2d");
                const tempImg = new Image();
                tempImg.onload = function () {
                    if (ctx) {
                        ctx.clearRect(0, 0, el.width, el.height);
                        ctx.drawImage(tempImg, 0, 0, el.width, el.height);
                    }
                };
                tempImg.src = translatedDataUri;
                return "OK";
            } catch (e) {
                return "ERROR:" + (e && e.message ? e.message : "canvas_draw");
            }
        }
        const img = el;
        try {
            ["data-src", "data-original", "data-lazy-src", "data-srcset", "srcset"].forEach((attr) => {
                const v = img.getAttribute(attr);
                if (v) {
                    img.setAttribute("data-manga-orig-" + attr, v);
                    img.removeAttribute(attr);
                }
            });
            if (img.parentElement && img.parentElement.tagName === "PICTURE") {
                img.parentElement.querySelectorAll("source").forEach((s) => {
                    const ss = s.getAttribute("srcset");
                    if (ss) {
                        s.setAttribute("data-manga-orig-srcset", ss);
                        s.setAttribute("srcset", translatedDataUri);
                    }
                });
            }
            img.onload = null;
            img.onerror = null;
            img.loading = "eager";
            img.dataset.translatedUri = translatedDataUri;
            img.dataset.mangaTranslated = "1";
            img.src = translatedDataUri;
            return "OK";
        } catch (e) {
            return "ERROR:" + (e && e.message ? e.message : "unknown");
        }
    };

    window.mangaToggleOriginal = function (id, fallbackOriginalSrc) {
        const img = findTargetImageElement(id, fallbackOriginalSrc);
        if (img && img.dataset.translatedUri) {
            if (img.tagName === "CANVAS" || img.dataset.mangaIsCanvas === "1") {
                const currentlyTranslated = img.dataset.mangaTranslated === "1";
                const nextUri = currentlyTranslated ? (img.dataset.originalSrc || "") : img.dataset.translatedUri;
                if (!nextUri) return false;
                const ctx = img.getContext("2d");
                const swapImg = new Image();
                swapImg.onload = function () {
                    if (ctx) {
                        ctx.clearRect(0, 0, img.width, img.height);
                        ctx.drawImage(swapImg, 0, 0, img.width, img.height);
                    }
                };
                swapImg.src = nextUri;
                img.dataset.mangaTranslated = currentlyTranslated ? "0" : "1";
                return !currentlyTranslated;
            }
            const isTranslated = (img.src === img.dataset.translatedUri);
            const orig = img.dataset.originalSrc || fallbackOriginalSrc || "";
            img.onload = null;
            img.onerror = null;
            img.src = isTranslated ? orig : img.dataset.translatedUri;
            img.dataset.mangaTranslated = isTranslated ? "0" : "1";
            if (img.parentElement && img.parentElement.tagName === "PICTURE") {
                img.parentElement.querySelectorAll("source").forEach((s) => {
                    const saved = s.getAttribute("data-manga-orig-srcset");
                    if (isTranslated && saved) {
                        s.setAttribute("srcset", saved);
                    } else if (!isTranslated) {
                        s.setAttribute("srcset", img.dataset.translatedUri);
                    }
                });
            }
            return !isTranslated;
        }
        return false;
    };

    window.__mangaCheckChapterUrl = function () {
        if (syncChapterUrlIfChanged()) {
            setTimeout(() => scanImages(true), 220);
        }
    };

    window.mangaSetBottomClearance = function (clearancePx) {
        try {
            const h = Math.max(0, Math.round(Number(clearancePx) || 0));
            bridgeState.bottomClearancePx = h;
            const smartRoot = document.getElementById("manga-smart-scroll-root");
            const isHorizontal = !!(smartRoot && (
                smartRoot.classList.contains("layout-horizontal-ltr") ||
                smartRoot.classList.contains("layout-horizontal-rtl")
            ));
            let spacer = document.getElementById("__manga_bottom_spacer");
            if (isHorizontal || h <= 0) {
                if (spacer) spacer.style.height = "0px";
                return;
            }
            if (!document.body) return;
            if (!spacer) {
                spacer = document.createElement("div");
                spacer.id = "__manga_bottom_spacer";
                spacer.style.cssText = "width:100%;pointer-events:none;background:transparent;display:block;clear:both;flex-shrink:0;";
                document.body.appendChild(spacer);
            } else if (document.body.lastElementChild !== spacer) {
                document.body.appendChild(spacer);
            }
            const targetH = h + "px";
            if (spacer.style.height !== targetH) {
                spacer.style.height = targetH;
            }
        } catch (e) {}
    };

    if (!bridgeState.hooksInstalled) {
        bridgeState.hooksInstalled = true;

        const wrapHistory = function (methodName) {
            const orig = history[methodName];
            if (typeof orig !== "function") return;
            history[methodName] = function () {
                const ret = orig.apply(this, arguments);
                setTimeout(() => {
                    if (syncChapterUrlIfChanged()) {
                        setTimeout(() => scanImages(true), 240);
                    }
                }, 0);
                return ret;
            };
        };
        wrapHistory("pushState");
        wrapHistory("replaceState");

        window.addEventListener("popstate", () => {
            if (syncChapterUrlIfChanged()) {
                setTimeout(() => scanImages(true), 240);
            }
        });

        window.addEventListener("hashchange", () => {
            if (window.location.hash && window.location.hash.startsWith("#/")) {
                if (syncChapterUrlIfChanged()) {
                    setTimeout(() => scanImages(true), 240);
                }
            }
        });

        if (document.readyState === "complete" || document.readyState === "interactive") {
            setTimeout(() => scanImages(false), 150);
        } else {
            window.addEventListener("DOMContentLoaded", () => scanImages(false));
        }
        window.addEventListener("load", () => {
            scanImages(false);
            setTimeout(() => scanImages(false), 600);
        });
        window.__mangaLastScrollAt = 0;
        const scheduleIdleRescan = function (delayMs) {
            clearTimeout(window.__mangaScrollTimer);
            window.__mangaScrollTimer = setTimeout(() => {
                const elapsed = Date.now() - (window.__mangaLastScrollAt || 0);
                if (elapsed < 440) {
                    scheduleIdleRescan(480 - elapsed);
                    return;
                }
                scanImages(false);
            }, delayMs);
        };

        window.addEventListener("scroll", () => {
            window.__mangaLastScrollAt = Date.now();
            scheduleIdleRescan(480);
        }, { passive: true });
        document.addEventListener("click", () => {
            setTimeout(() => scanImages(false), 380);
        }, { passive: true });

        const observer = new MutationObserver(() => {
            clearTimeout(window.__mangaMutationTimer);
            window.__mangaMutationTimer = setTimeout(() => {
                const elapsed = Date.now() - (window.__mangaLastScrollAt || 0);
                if (elapsed < 480) {
                    scheduleIdleRescan(500 - elapsed);
                    return;
                }
                scanImages(false);
            }, 520);
        });
        observer.observe(document.body || document.documentElement, {
            childList: true,
            subtree: true,
            attributes: true,
            attributeFilter: ["src", "data-src", "data-original", "data-lazy-src", "data-full-src", "data-srcset", "srcset"]
        });
    } else {
        window.__mangaCheckChapterUrl();
        scanImages(false);
    }
})();
