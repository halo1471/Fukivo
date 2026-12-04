(function () {
  'use strict';

  var SCROLL_INTERVAL_MS = 400;
  var MAX_SCROLL_MS = 60000;
  var MIN_SIZE_PX = 300;
  var PROBE_TIMEOUT_MS = 4000;
  var PROBE_CONCURRENCY = 6;
  var PAGE_RETRY_ATTEMPTS = 3;
  var PAGE_RETRY_WAIT_MS = 700;

  var BLACKLIST_SELECTOR = [
    '#comments',
    '.comments',
    '.comment',
    '.comment-list',
    '#disqus_thread',
    '.disqus',
    '[id*="comment"]',
    '[class*="comment"]',
    '[class*="reply"]',
    '[class*="avatar"]',
    'footer',
    'aside',
    'header',
    'nav',
    '[class*="sidebar"]',
    '[class*="related"]',
    '[class*="recommend"]'
  ].join(', ');

  var BOTTOM_STOP_SELECTOR = [
    '#comments',
    '.comments',
    '.comment',
    '.comment-list',
    '#disqus_thread',
    '.disqus',
    '[id*="comment"]',
    '[class*="comment"]',
    'footer',
    '[class*="related"]',
    '[class*="recommend"]'
  ].join(', ');

  var SPECIFIC_PAGE_SELECTORS = [
    '.rpage-page',
    '.page-break',
    '.reading-content > div'
  ];

  var GENERIC_PAGE_SELECTORS = [
    '[class*="page"][data-page]',
    '[data-page]'
  ];

  var PAGED_MODE_WARNING =
    'Bu site sayfalı modda, okuyucu ayarlarından uzun şerit moduna geçip tekrar dene.';

  window.__panelCeviriCaptureProgress = 0;
  window.__panelCeviriCaptureRunning = false;
  window.__panelCeviriCaptureCancelled = false;
  window.__panelCeviriCaptureWarning = null;
  window.__panelCeviriCaptureMode = 'unknown';

  function sleep(ms) {
    return new Promise(function (resolve) { setTimeout(resolve, ms); });
  }

  function log() {
    try {
      var args = Array.prototype.slice.call(arguments);
      args.unshift('[PanelCeviri]');
      console.log.apply(console, args);
    } catch (error) {
      // log kanalı yok
    }
  }

  function isCancelled() {
    return window.__panelCeviriCaptureCancelled === true;
  }

  function setProgress(value) {
    window.__panelCeviriCaptureProgress = Math.max(0, Math.min(100, Math.round(value)));
  }

  function isBlacklisted(element) {
    if (!element || element.nodeType !== 1) return false;
    try {
      return element.closest(BLACKLIST_SELECTOR) !== null;
    } catch (error) {
      return false;
    }
  }

  function absoluteUrl(raw) {
    if (raw === null || raw === undefined) return null;
    var value = String(raw).trim();
    if (!value) return null;
    value = value.replace(/^['"]+|['"]+$/g, '');
    if (!value || value === 'about:blank' || value.charAt(0) === '#') return null;
    if (value.indexOf('data:') === 0 || value.indexOf('blob:') === 0) return value;
    try {
      return new URL(value, document.baseURI).href;
    } catch (error) {
      return null;
    }
  }

  function bestFromSrcset(srcset) {
    if (!srcset) return null;
    var bestUrl = null;
    var bestWidth = -1;
    var bestDensity = -1;
    srcset.split(',').forEach(function (part) {
      var pieces = part.trim().split(/\s+/);
      if (!pieces.length || !pieces[0]) return;
      var url = pieces[0];
      var descriptor = pieces[1] || '';
      if (descriptor.slice(-1) === 'w') {
        var width = parseInt(descriptor.slice(0, -1), 10) || 0;
        if (width > bestWidth) {
          bestWidth = width;
          bestUrl = url;
        }
      } else if (descriptor.slice(-1) === 'x') {
        var density = parseFloat(descriptor.slice(0, -1)) || 1;
        if (bestWidth < 0 && density > bestDensity) {
          bestDensity = density;
          bestUrl = url;
        }
      } else if (bestUrl === null) {
        bestUrl = url;
      }
    });
    return bestUrl;
  }

  function imageType(url) {
    if (url.indexOf('blob:') === 0) return 'blob';
    if (url.indexOf('data:') === 0) return 'data';
    return 'http';
  }

  function isPlaceholderUrl(url) {
    if (!url) return true;
    return url === 'about:blank' || url.indexOf('data:image/svg+xml') === 0;
  }

  function isGifUrl(url) {
    if (!url) return false;
    var path = String(url).split('?')[0].split('#')[0].toLowerCase();
    return path.length > 4 && path.slice(-4) === '.gif';
  }

  function readNoReferrer(element) {
    if (!element) return false;
    try {
      var attr = element.getAttribute && element.getAttribute('referrerpolicy');
      if (attr && attr.toLowerCase() === 'no-referrer') return true;
      var prop = element.referrerPolicy;
      return typeof prop === 'string' && prop.toLowerCase() === 'no-referrer';
    } catch (error) {
      return false;
    }
  }

  function readNoReferrerWithFallback(element) {
    if (readNoReferrer(element)) return true;
    if (element && element.parentElement) {
      var parent = element.parentElement;
      if (parent.tagName === 'IMG' && readNoReferrer(parent)) return true;
      var image = parent.querySelector ? parent.querySelector('img') : null;
      if (image && readNoReferrer(image)) return true;
    }
    return false;
  }

  function attributeSize(element) {
    if (!element || !element.getAttribute) return { width: 0, height: 0 };
    var width = parseInt(element.getAttribute('width'), 10) || 0;
    var height = parseInt(element.getAttribute('height'), 10) || 0;
    if (width > 0 && height > 0) return { width: width, height: height };
    try {
      var style = element.style || {};
      var styleWidth = parseFloat(style.width);
      var styleHeight = parseFloat(style.height);
      if (styleWidth > 0 && styleHeight > 0) {
        return { width: Math.round(styleWidth), height: Math.round(styleHeight) };
      }
    } catch (error) {
      // ölçü okunamadı
    }
    return { width: 0, height: 0 };
  }

  function pageSizeHint(element) {
    var node = element;
    var depth = 0;
    while (node && node.nodeType === 1 && depth < 4) {
      var style = null;
      try {
        style = window.getComputedStyle(node);
      } catch (error) {
        style = null;
      }
      if (style) {
        var pageWidth = parseFloat(style.getPropertyValue('--rpage-page-w')) ||
          parseFloat(style.getPropertyValue('--page-w'));
        var width = parseFloat(style.width);
        var aspect = style.aspectRatio || style.getPropertyValue('aspect-ratio');
        var ratio = 0;
        if (aspect && String(aspect).indexOf('/') > -1) {
          var parts = String(aspect).split('/');
          var numerator = parseFloat(parts[0]) || 0;
          var denominator = parseFloat(parts[1]) || 0;
          if (numerator > 0 && denominator > 0) ratio = numerator / denominator;
        }
        if (pageWidth > 0 && ratio > 0) {
          return {
            width: Math.round(pageWidth),
            height: Math.round(pageWidth / ratio)
          };
        }
        if (pageWidth > 0) {
          return { width: Math.round(pageWidth), height: 0 };
        }
        if (ratio > 0 && width > 0) {
          return { width: Math.round(width), height: Math.round(width / ratio) };
        }
      }
      node = node.parentElement;
      depth += 1;
    }
    return { width: 0, height: 0 };
  }

  function estimateSize(element) {
    var attr = attributeSize(element);
    if (attr.width > 0 && attr.height > 0) return attr;
    return pageSizeHint(element);
  }

  function naturalSize(element, url) {
    if (!element || element.tagName !== 'IMG') return null;
    var current = element.currentSrc || element.src || '';
    if (!current || absoluteUrl(current) !== url) return null;
    var width = element.naturalWidth || 0;
    var height = element.naturalHeight || 0;
    if (width >= MIN_SIZE_PX && height >= MIN_SIZE_PX) {
      return { width: width, height: height };
    }
    return null;
  }

  function probeSize(url, cache) {
    if (Object.prototype.hasOwnProperty.call(cache, url)) {
      return Promise.resolve(cache[url]);
    }
    return new Promise(function (resolve) {
      var image = new Image();
      var settled = false;
      var timer = setTimeout(function () { finish(0, 0); }, PROBE_TIMEOUT_MS);

      function finish(width, height) {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        image.onload = null;
        image.onerror = null;
        var result = { width: width || 0, height: height || 0 };
        cache[url] = result;
        resolve(result);
      }

      image.onload = function () {
        finish(image.naturalWidth || 0, image.naturalHeight || 0);
      };
      image.onerror = function () { finish(0, 0); };
      try {
        image.src = url;
      } catch (error) {
        finish(0, 0);
      }
    });
  }

  function passesSizeFilter(size, hint) {
    var width = size.width || 0;
    var height = size.height || 0;
    if (width > 0 && height > 0) {
      return width >= MIN_SIZE_PX && height >= MIN_SIZE_PX;
    }
    var hintWidth = hint.width || 0;
    var hintHeight = hint.height || 0;
    if (hintWidth > 0 && hintHeight > 0) {
      return hintWidth >= MIN_SIZE_PX && hintHeight >= MIN_SIZE_PX;
    }
    return true;
  }

  function isInsidePage(element) {
    try {
      return !!(element && element.closest && element.closest('.rpage-page'));
    } catch (error) {
      return false;
    }
  }

  function pushUrl(out, raw, element, noReferrer) {
    if (raw === null || raw === undefined) return;
    if (typeof raw === 'string' && raw.trim() === '') return;
    var url = absoluteUrl(raw);
    if (!url || isPlaceholderUrl(url)) return;
    // Yorumlardaki GIF'ler manhwa sayfası değildir. Sayfa kapsayıcısı
    // dışındaki GIF görsellerini toplama.
    if (isGifUrl(url) && !isInsidePage(element)) return;
    for (var i = 0; i < out.length; i += 1) {
      if (out[i].url === url) {
        if (noReferrer) out[i].noReferrer = true;
        return;
      }
    }
    out.push({ url: url, element: element, noReferrer: noReferrer === true });
  }

  function extractFromImage(image, out, seen) {
    if (!image || seen.has(image)) return;
    seen.add(image);
    var noReferrer = readNoReferrer(image);
    pushUrl(out, image.getAttribute('src'), image, noReferrer);
    pushUrl(out, image.getAttribute('data-src'), image, noReferrer);
    pushUrl(out, image.getAttribute('data-original'), image, noReferrer);
    pushUrl(out, image.getAttribute('data-lazy-src'), image, noReferrer);
    pushUrl(out, image.getAttribute('data-lazy'), image, noReferrer);
    pushUrl(out, bestFromSrcset(image.getAttribute('srcset')), image, noReferrer);
    if (image.currentSrc) pushUrl(out, image.currentSrc, image, noReferrer);
    var picture = image.closest ? image.closest('picture') : null;
    if (picture) {
      var sources = picture.querySelectorAll('source');
      for (var i = 0; i < sources.length; i += 1) {
        extractFromSource(sources[i], out, seen);
      }
    }
  }

  function extractFromSource(source, out, seen) {
    if (!source || seen.has(source)) return;
    seen.add(source);
    var noReferrer = readNoReferrerWithFallback(source);
    pushUrl(out, source.getAttribute('src'), source, noReferrer);
    pushUrl(out, bestFromSrcset(source.getAttribute('srcset')), source, noReferrer);
  }

  function extractFromSvgImage(svgImage, out, seen) {
    if (!svgImage || seen.has(svgImage)) return;
    seen.add(svgImage);
    var noReferrer = readNoReferrer(svgImage);
    pushUrl(out, svgImage.getAttribute('href'), svgImage, noReferrer);
    pushUrl(out, svgImage.getAttribute('xlink:href'), svgImage, noReferrer);
    try {
      pushUrl(
        out,
        svgImage.getAttributeNS('http://www.w3.org/1999/xlink', 'href'),
        svgImage,
        noReferrer
      );
    } catch (error) {
      // xlink ad alanı yok
    }
  }

  function extractBackground(element, out, seen) {
    if (!element || seen.has(element)) return;
    seen.add(element);
    var background = '';
    try {
      background = window.getComputedStyle(element).backgroundImage;
    } catch (error) {
      return;
    }
    if (!background || background === 'none') return;
    var pattern = /url\((["']?)(.*?)\1\)/g;
    var match;
    while ((match = pattern.exec(background)) !== null) {
      pushUrl(out, match[2], element, readNoReferrer(element));
    }
  }

  function collectFromRoot(root) {
    var out = [];
    var seen = new Set();
    if (!root || root.nodeType !== 1 || isBlacklisted(root)) return out;

    var tag = root.tagName ? root.tagName.toUpperCase() : '';
    if (tag === 'IMG') extractFromImage(root, out, seen);
    else if (tag === 'SOURCE') extractFromSource(root, out, seen);
    else if (tag === 'IMAGE') extractFromSvgImage(root, out, seen);

    var images = root.querySelectorAll ? root.querySelectorAll('img') : [];
    for (var i = 0; i < images.length; i += 1) {
      if (!isBlacklisted(images[i])) extractFromImage(images[i], out, seen);
    }
    var sources = root.querySelectorAll ? root.querySelectorAll('source') : [];
    for (var j = 0; j < sources.length; j += 1) {
      if (!isBlacklisted(sources[j])) extractFromSource(sources[j], out, seen);
    }
    var svgImages = root.querySelectorAll ? root.querySelectorAll('svg image') : [];
    for (var k = 0; k < svgImages.length; k += 1) {
      if (!isBlacklisted(svgImages[k])) extractFromSvgImage(svgImages[k], out, seen);
    }

    extractBackground(root, out, seen);
    var descendants = root.querySelectorAll ? root.querySelectorAll('*') : [];
    for (var m = 0; m < descendants.length; m += 1) {
      if (!isBlacklisted(descendants[m])) extractBackground(descendants[m], out, seen);
    }
    return out;
  }

  function pickBestCandidate(candidates) {
    var visual = [];
    for (var i = 0; i < candidates.length; i += 1) {
      var tag = candidates[i].element && candidates[i].element.tagName
        ? candidates[i].element.tagName.toUpperCase()
        : '';
      if (tag === 'IMG' || tag === 'IMAGE') visual.push(candidates[i]);
    }
    var pool = visual.length ? visual : candidates;
    return pool.length ? pool[0] : null;
  }

  function forceLoadLazyImages(root) {
    if (!root) return;
    var images = [];
    if (root.tagName === 'IMG') {
      images = [root];
    } else if (root.querySelectorAll) {
      images = root.querySelectorAll('img');
    }
    for (var i = 0; i < images.length; i += 1) {
      var image = images[i];
      if (image.getAttribute('loading') === 'lazy' || image.loading === 'lazy') {
        image.removeAttribute('loading');
        image.loading = 'eager';
      }
      var lazyAttrs = ['data-src', 'data-original', 'data-lazy-src', 'data-lazy'];
      for (var a = 0; a < lazyAttrs.length; a += 1) {
        var value = image.getAttribute(lazyAttrs[a]);
        if (value && !isPlaceholderUrl(value)) {
          var absolute = absoluteUrl(value);
          if (absolute && image.src !== absolute) {
            try { image.src = absolute; } catch (error) { /* yoksay */ }
          }
          break;
        }
      }
    }
  }

  function pageSortValue(element) {
    var raw = element.getAttribute ? element.getAttribute('data-page') : null;
    if (raw === null) return null;
    var parsed = parseInt(raw, 10);
    return isNaN(parsed) ? null : parsed;
  }

  function orderByDataPage(elements) {
    return elements.slice().sort(function (a, b) {
      var pageA = pageSortValue(a);
      var pageB = pageSortValue(b);
      if (pageA !== null && pageB !== null && pageA !== pageB) return pageA - pageB;
      if (pageA !== null && pageB === null) return -1;
      if (pageA === null && pageB !== null) return 1;
      try {
        var position = a.compareDocumentPosition(b);
        if (position & Node.DOCUMENT_POSITION_FOLLOWING) return -1;
        if (position & Node.DOCUMENT_POSITION_PRECEDING) return 1;
      } catch (error) {
        // DOM sırası okunamadı
      }
      return 0;
    });
  }

  function looksLikePage(element) {
    var className = element.className && typeof element.className === 'string'
      ? element.className
      : '';
    if (/page/i.test(className)) return true;
    if (element.hasAttribute('data-page')) {
      var rect = element.getBoundingClientRect();
      return rect.height > 300 && rect.width > 100;
    }
    return false;
  }

  function looksLikePageContent(element) {
    if (!element) return false;
    if (element.hasAttribute && element.hasAttribute('data-page')) return true;
    if (element.querySelector && element.querySelector('img, picture, svg image')) return true;
    try {
      var background = window.getComputedStyle(element).backgroundImage;
      if (background && background !== 'none') return true;
    } catch (error) {
      // stil okunamadı
    }
    var rect = element.getBoundingClientRect();
    return rect.height > 200 && rect.width > 100;
  }

  function findExplicitPageContainers() {
    var groups = [SPECIFIC_PAGE_SELECTORS, GENERIC_PAGE_SELECTORS];
    for (var g = 0; g < groups.length; g += 1) {
      for (var s = 0; s < groups[g].length; s += 1) {
        var selector = groups[g][s];
        var found;
        try {
          found = document.querySelectorAll(selector);
        } catch (error) {
          continue;
        }
        var isGeneric = g === 1;
        var isStrong = selector === '.rpage-page';
        var list = Array.prototype.filter.call(found, function (element) {
          if (!element || element.nodeType !== 1 || isBlacklisted(element)) return false;
          if (!isStrong && !looksLikePageContent(element)) return false;
          if (isGeneric && !looksLikePage(element)) return false;
          return true;
        });
        if (list.length) return orderByDataPage(list);
      }
    }
    return null;
  }

  function hasAspectRatio(element) {
    try {
      var style = window.getComputedStyle(element);
      var aspect = style.aspectRatio || style.getPropertyValue('aspect-ratio');
      return !!aspect && aspect !== 'auto';
    } catch (error) {
      return false;
    }
  }

  function findRepeatedSiblingPages() {
    var parents = document.querySelectorAll('body *');
    var best = null;
    var bestScore = 0;

    for (var p = 0; p < parents.length; p += 1) {
      var parent = parents[p];
      if (isBlacklisted(parent)) continue;
      var children = Array.prototype.filter.call(parent.children || [], function (child) {
        return child.nodeType === 1 && !isBlacklisted(child);
      });
      if (children.length < 3) continue;

      var groups = {};
      for (var c = 0; c < children.length; c += 1) {
        var rect = children[c].getBoundingClientRect();
        if (rect.width < 50) continue;
        var key = Math.round(rect.width) + ':' + Math.round(rect.left);
        if (!groups[key]) groups[key] = [];
        groups[key].push({ element: children[c], rect: rect });
      }

      var keys = Object.keys(groups);
      for (var k = 0; k < keys.length; k += 1) {
        var group = groups[keys[k]];
        if (group.length < 3) continue;

        var stacked = true;
        for (var i = 1; i < group.length; i += 1) {
          if (group[i].rect.top < group[i - 1].rect.top - 2) {
            stacked = false;
            break;
          }
        }

        var aspectCount = 0;
        for (var a = 0; a < group.length; a += 1) {
          if (hasAspectRatio(group[a].element)) aspectCount += 1;
        }
        if (!stacked && aspectCount < 3) continue;

        var score = group.length + aspectCount;
        if (score > bestScore) {
          bestScore = score;
          best = group.map(function (item) { return item.element; });
        }
      }
    }
    return best;
  }

  function findPageContainers() {
    var explicit = findExplicitPageContainers();
    if (explicit && explicit.length) return explicit;
    var repeated = findRepeatedSiblingPages();
    if (repeated && repeated.length >= 3) return orderByDataPage(repeated);
    return null;
  }

  function usableImageUrl(image) {
    if (!image || image.tagName !== 'IMG') return null;
    var candidates = [
      image.currentSrc,
      image.getAttribute('src'),
      image.getAttribute('data-src'),
      image.getAttribute('data-original'),
      image.getAttribute('data-lazy-src'),
      image.getAttribute('data-lazy')
    ];
    for (var i = 0; i < candidates.length; i += 1) {
      var raw = candidates[i];
      if (!raw) continue;
      var url = absoluteUrl(raw);
      if (url && !isPlaceholderUrl(url)) return url;
    }
    return null;
  }

  function directPageCandidate(pageElement) {
    var image = null;
    try {
      image = pageElement.querySelector('img.rpage-page__img') ||
        pageElement.querySelector('img');
    } catch (error) {
      image = null;
    }
    var url = usableImageUrl(image);
    if (!url) return null;
    return {
      url: url,
      element: image,
      noReferrer: readNoReferrer(image)
    };
  }

  async function resolvePageImage(pageElement) {
    // Hızlı yol: görsel zaten DOM'da ve kaynağı hazır.
    var direct = directPageCandidate(pageElement);
    if (direct) {
      return {
        failed: false,
        url: direct.url,
        element: direct.element,
        noReferrer: direct.noReferrer
      };
    }

    var attempt = 0;
    while (attempt < PAGE_RETRY_ATTEMPTS && !isCancelled()) {
      attempt += 1;
      try {
        pageElement.scrollIntoView({ behavior: 'instant', block: 'center' });
      } catch (error) {
        try { pageElement.scrollIntoView(); } catch (ignored) { /* yoksay */ }
      }
      forceLoadLazyImages(pageElement);
      await sleep(PAGE_RETRY_WAIT_MS);
      if (isCancelled()) break;

      var found = directPageCandidate(pageElement);
      if (found) {
        return {
          failed: false,
          url: found.url,
          element: found.element,
          noReferrer: found.noReferrer
        };
      }
      var chosen = pickBestCandidate(collectFromRoot(pageElement));
      if (chosen) {
        return {
          failed: false,
          url: chosen.url,
          element: chosen.element,
          noReferrer: chosen.noReferrer === true
        };
      }
    }

    var hint = pageSizeHint(pageElement);
    return { failed: true, width: hint.width || 0, height: hint.height || 0 };
  }

  async function collectPageResults(pageElements) {
    var results = [];
    var total = pageElements.length || 1;
    for (var i = 0; i < pageElements.length; i += 1) {
      if (isCancelled()) break;
      setProgress(5 + Math.round(((i + 1) / total) * 90));
      var page = await resolvePageImage(pageElements[i]);
      if (page.failed) {
        log('sayfa ' + (i + 1) + ' yüklenemedi, yer tutucu eklendi');
        results.push({
          url: '',
          type: 'http',
          width: page.width || 0,
          height: page.height || 0,
          index: results.length,
          noReferrer: false,
          failed: true
        });
        continue;
      }
      var size = attributeSize(page.element);
      if (!size.width || !size.height) {
        size = naturalSize(page.element, page.url) || { width: 0, height: 0 };
      }
      if (!size.width || !size.height) {
        size = pageSizeHint(pageElements[i]);
      }
      results.push({
        url: page.url,
        type: imageType(page.url),
        width: size.width || 0,
        height: size.height || 0,
        index: results.length,
        noReferrer: page.noReferrer === true,
        failed: false
      });
      if (i % 5 === 0) {
        log('sayfa ' + (i + 1) + '/' + pageElements.length + ' -> ' + page.url);
      }
    }
    return results;
  }

  function collectRoots(selector) {
    var trimmed = (selector || '').trim();
    if (!trimmed) return [document.body || document.documentElement];
    var found;
    try {
      found = document.querySelectorAll(trimmed);
    } catch (error) {
      return [document.body || document.documentElement];
    }
    var roots = [];
    for (var i = 0; i < found.length; i += 1) {
      if (!isBlacklisted(found[i])) roots.push(found[i]);
    }
    return roots.length ? roots : [document.body || document.documentElement];
  }

  function collectGlobalCandidates(selector) {
    var roots = collectRoots(selector);
    var out = [];
    var seenUrls = {};
    roots.forEach(function (root) {
      var found = collectFromRoot(root);
      found.forEach(function (candidate) {
        var existing = seenUrls[candidate.url];
        if (existing) {
          if (candidate.noReferrer) existing.noReferrer = true;
          return;
        }
        seenUrls[candidate.url] = candidate;
        out.push(candidate);
      });
    });
    out.sort(function (a, b) {
      if (a.element === b.element) return 0;
      try {
        var position = a.element.compareDocumentPosition(b.element);
        if (position & Node.DOCUMENT_POSITION_FOLLOWING) return -1;
        if (position & Node.DOCUMENT_POSITION_PRECEDING) return 1;
      } catch (error) {
        // DOM sırası okunamadı
      }
      return 0;
    });
    return out;
  }

  async function resolveCandidates(candidates) {
    var results = [];
    var cache = {};
    var cursor = 0;
    var completed = 0;
    var total = candidates.length;
    var sizes = new Array(total);

    async function worker() {
      while (true) {
        var index = cursor;
        cursor += 1;
        if (index >= total || isCancelled()) return;
        var candidate = candidates[index];
        var natural = naturalSize(candidate.element, candidate.url);
        var hint = estimateSize(candidate.element);
        var size = natural;
        if (!size && hint.width > 0 && hint.height > 0) size = hint;
        if (!size) size = await probeSize(candidate.url, cache);
        sizes[index] = size || { width: 0, height: 0 };
        completed += 1;
        setProgress(88 + Math.round((completed / total) * 12));
      }
    }

    var workers = [];
    var count = Math.min(PROBE_CONCURRENCY, total);
    for (var i = 0; i < count; i += 1) workers.push(worker());
    await Promise.all(workers);

    for (var j = 0; j < total; j += 1) {
      var size = sizes[j] || { width: 0, height: 0 };
      var hint = estimateSize(candidates[j].element);
      if (!passesSizeFilter(size, hint)) continue;
      results.push({
        url: candidates[j].url,
        type: imageType(candidates[j].url),
        width: size.width || hint.width || 0,
        height: size.height || hint.height || 0,
        index: results.length,
        noReferrer: candidates[j].noReferrer === true,
        failed: false
      });
    }
    return results;
  }

  function findLargestScrollableContainer() {
    var best = null;
    var bestHeight = 0;
    var all = document.querySelectorAll('body *');
    for (var i = 0; i < all.length; i += 1) {
      var element = all[i];
      if (isBlacklisted(element)) continue;
      if (element.scrollHeight > element.clientHeight + 20 && element.clientHeight > 100) {
        var style = null;
        try {
          style = window.getComputedStyle(element);
        } catch (error) {
          style = null;
        }
        if (!style) continue;
        var overflow = style.overflowY;
        if (overflow === 'auto' || overflow === 'scroll' || overflow === 'overlay') {
          if (element.scrollHeight > bestHeight) {
            bestHeight = element.scrollHeight;
            best = element;
          }
        }
      }
    }
    return best;
  }

  function forceLoadVisibleImages() {
    var images = document.querySelectorAll('img');
    var viewportHeight = window.innerHeight || 800;
    for (var i = 0; i < images.length; i += 1) {
      var image = images[i];
      if (isBlacklisted(image)) continue;
      var rect = image.getBoundingClientRect();
      if (rect.bottom >= -200 && rect.top <= viewportHeight + 400) {
        forceLoadLazyImages(image);
      }
    }
  }

  function reachedBlacklistedBottom(inner) {
    var scrolled = (window.scrollY || 0) + (inner ? inner.scrollTop : 0);
    if (scrolled < 200) return false;
    var viewportHeight = window.innerHeight || 800;
    var nodes = document.querySelectorAll(BOTTOM_STOP_SELECTOR);
    for (var i = 0; i < nodes.length; i += 1) {
      var rect = nodes[i].getBoundingClientRect();
      if (rect.height > 20 && rect.top >= 0 && rect.top < viewportHeight * 0.85) {
        return true;
      }
    }
    return false;
  }

  async function autoScroll() {
    var started = Date.now();
    var inner = findLargestScrollableContainer();
    var lastHeight = 0;
    var stableRounds = 0;
    var step = Math.max(1, Math.floor((window.innerHeight || 800) / 2));

    forceLoadVisibleImages();

    while (!isCancelled()) {
      var elapsed = Date.now() - started;
      if (elapsed >= MAX_SCROLL_MS) break;

      var previousY = window.scrollY;
      try {
        window.scrollBy(0, step);
      } catch (error) {
        // yoksay
      }
      if (window.scrollY === previousY) {
        if (document.documentElement) document.documentElement.scrollTop += step;
        if (document.body) document.body.scrollTop += step;
      }
      if (inner) {
        inner.scrollTop += step;
        try { inner.dispatchEvent(new Event('scroll', { bubbles: true })); } catch (error) { /* yoksay */ }
      }
      try { window.dispatchEvent(new Event('scroll')); } catch (error) { /* yoksay */ }

      await sleep(SCROLL_INTERVAL_MS);
      if (isCancelled()) break;

      forceLoadVisibleImages();

      var height = Math.max(
        document.documentElement ? document.documentElement.scrollHeight : 0,
        document.body ? document.body.scrollHeight : 0,
        inner ? inner.scrollHeight : 0
      );
      if (height === lastHeight) {
        stableRounds += 1;
      } else {
        stableRounds = 0;
        lastHeight = height;
      }
      setProgress(Math.min(80, (elapsed / MAX_SCROLL_MS) * 80));

      if (reachedBlacklistedBottom(inner)) break;
      if (stableRounds >= 3) break;
    }

    try { window.scrollTo(0, 0); } catch (error) { /* yoksay */ }
    if (inner) inner.scrollTop = 0;
    await sleep(200);
  }

  function sendResult(callbackName, payload) {
    if (isCancelled()) return;
    try {
      var parts = String(callbackName || '').split('.');
      if (!parts.length || !parts[0]) return;
      var receiver = window;
      for (var i = 0; i < parts.length - 1; i += 1) {
        receiver = receiver ? receiver[parts[i]] : null;
      }
      var fn = receiver ? receiver[parts[parts.length - 1]] : null;
      if (typeof fn === 'function') {
        // Alıcıyı koru: Android köprüsü "this" bağlamı olmadan çağrılırsa
        // sessizce düşebiliyor ve tarama %100'de takılı kalıyor.
        fn.call(receiver, payload);
        log('sonuç gönderildi');
      } else {
        log('köprü bulunamadı: ' + callbackName);
      }
    } catch (error) {
      log('sonuç gönderilemedi: ' + error);
    }
  }

  async function run(selector, callbackName) {
    if (window.__panelCeviriCaptureRunning) return;
    window.__panelCeviriCaptureRunning = true;
    window.__panelCeviriCaptureCancelled = false;
    window.__panelCeviriCaptureWarning = null;
    window.__panelCeviriCaptureMode = 'unknown';
    setProgress(0);

    var warning = null;
    var mode = 'unknown';
    var results = [];
    var trimmed = (selector || '').trim();

    try {
      // Önce gerçek sayfa kapsayıcılarını ara. comix.to gibi okuyucularda
      // sayfalar `.rpage-page[data-page]` içinde sanallaştırılmış olarak durur;
      // global kaydırma bu sayfaları kaçırır. Bu yüzden sayfa kapsayıcısı
      // bulunduysa doğrudan sayfa sayfa ilerle.
      var pages = findPageContainers();
      log('sayfa kapsayıcısı: ' + (pages ? pages.length : 0) +
        ', seçici: ' + (trimmed || '(yok)'));

      if (pages && pages.length) {
        mode = pages.length === 1 ? 'paged' : 'strip';
        if (pages.length === 1) warning = PAGED_MODE_WARNING;
        setProgress(2);
        results = await collectPageResults(pages);
      } else {
        await autoScroll();
        if (isCancelled()) return;
        setProgress(82);

        if (trimmed) {
          mode = 'selector';
          results = await resolveCandidates(collectGlobalCandidates(trimmed));
        } else {
          mode = 'auto';
          results = await resolveCandidates(collectGlobalCandidates(''));
        }
      }

      if (isCancelled()) return;

      window.__panelCeviriCaptureWarning = warning;
      window.__panelCeviriCaptureMode = mode;
      setProgress(100);
      log('tarama bitti: ' + results.length + ' görsel, mod=' + mode);
      sendResult(callbackName, JSON.stringify({
        images: results,
        warning: warning,
        readingMode: mode
      }));
    } catch (error) {
      log('tarama hatası: ' + error);
      if (!isCancelled()) {
        setProgress(100);
        sendResult(callbackName, JSON.stringify({
          images: [],
          warning: null,
          readingMode: 'unknown'
        }));
      }
    } finally {
      window.__panelCeviriCaptureRunning = false;
      if (typeof window.__panelCeviriOnRunFinished === 'function') {
        window.__panelCeviriOnRunFinished();
      }
    }
  }

  var pendingStart = null;

  window.__panelCeviriCancelCapture = function () {
    window.__panelCeviriCaptureCancelled = true;
    window.__panelCeviriCaptureProgress = 0;
  };

  window.__panelCeviriStartCapture = function (selector, callbackName) {
    if (window.__panelCeviriCaptureRunning) {
      pendingStart = { selector: selector, callbackName: callbackName };
      window.__panelCeviriCaptureCancelled = true;
      return;
    }
    run(selector, callbackName);
  };

  window.__panelCeviriOnRunFinished = function () {
    if (!pendingStart) return;
    var next = pendingStart;
    pendingStart = null;
    window.__panelCeviriStartCapture(next.selector, next.callbackName);
  };
})();
