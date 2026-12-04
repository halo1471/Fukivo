(function () {
  'use strict';

  var SCROLL_INTERVAL_MS = 400;
  var MAX_SCROLL_MS = 60000;
  var MIN_SIZE_PX = 300;
  var PROBE_TIMEOUT_MS = 4000;
  var PROBE_CONCURRENCY = 6;

  window.__panelCeviriCaptureProgress = 0;
  window.__panelCeviriCaptureRunning = false;
  window.__panelCeviriCaptureCancelled = false;

  function sleep(ms) {
    return new Promise(function (resolve) { setTimeout(resolve, ms); });
  }

  function nextFrame() {
    return new Promise(function (resolve) {
      if (typeof requestAnimationFrame === 'function') {
        requestAnimationFrame(function () { resolve(); });
      } else {
        setTimeout(resolve, 16);
      }
    });
  }

  function isCancelled() {
    return window.__panelCeviriCaptureCancelled === true;
  }

  function setProgress(value) {
    window.__panelCeviriCaptureProgress = Math.max(0, Math.min(100, Math.round(value)));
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

  function naturalSize(element, url) {
    if (!element || element.tagName !== 'IMG') return null;
    var current = element.currentSrc || element.src || '';
    if (!current) return null;
    // Yalnızca gerçekten yüklü olan adresin boyutuna güven. Lazy-load
    // yer tutucuları ayrıca ölçülsün.
    if (absoluteUrl(current) !== url) return null;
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

  function collectRoots(selector) {
    var trimmed = (selector || '').trim();
    if (!trimmed) return [document.documentElement];
    return Array.prototype.slice.call(document.querySelectorAll(trimmed));
  }

  function collectCandidates(roots) {
    var candidates = [];
    var sequence = 0;
    var seenImages = new Set();
    var seenBackgrounds = new Set();

    function push(raw, element) {
      var url = absoluteUrl(raw);
      if (!url) return;
      candidates.push({ url: url, element: element, sequence: sequence++ });
    }

    function processSource(source) {
      if (!source || seenImages.has(source)) return;
      seenImages.add(source);
      push(source.getAttribute('src'), source);
      push(bestFromSrcset(source.getAttribute('srcset')), source);
    }

    function processImage(image) {
      if (!image || seenImages.has(image)) return;
      seenImages.add(image);
      push(image.getAttribute('src'), image);
      push(image.getAttribute('data-src'), image);
      push(image.getAttribute('data-original'), image);
      push(image.getAttribute('data-lazy-src'), image);
      push(image.getAttribute('data-lazy'), image);
      push(bestFromSrcset(image.getAttribute('srcset')), image);

      var picture = image.closest ? image.closest('picture') : null;
      if (picture) {
        Array.prototype.forEach.call(picture.querySelectorAll('source'), processSource);
      }
    }

    function processBackground(element) {
      if (!element || seenBackgrounds.has(element)) return;
      seenBackgrounds.add(element);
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
        push(match[2], element);
      }
    }

    roots.forEach(function (root) {
      if (!root || root.nodeType !== 1) return;
      if (root.tagName === 'IMG') processImage(root);
      if (root.tagName === 'SOURCE') processSource(root);

      Array.prototype.forEach.call(root.querySelectorAll('img'), processImage);
      Array.prototype.forEach.call(root.querySelectorAll('source'), processSource);

      processBackground(root);
      var descendants = root.querySelectorAll('*');
      for (var i = 0; i < descendants.length; i += 1) {
        processBackground(descendants[i]);
      }
    });

    candidates.sort(function (a, b) {
      if (a.element === b.element) return a.sequence - b.sequence;
      try {
        var position = a.element.compareDocumentPosition(b.element);
        if (position & Node.DOCUMENT_POSITION_FOLLOWING) return -1;
        if (position & Node.DOCUMENT_POSITION_PRECEDING) return 1;
      } catch (error) {
        // Aşağıdaki sıra numarasına düş.
      }
      return a.sequence - b.sequence;
    });

    var unique = [];
    var seenUrls = new Set();
    candidates.forEach(function (candidate) {
      if (seenUrls.has(candidate.url)) return;
      seenUrls.add(candidate.url);
      unique.push(candidate);
    });
    return unique;
  }

  function resolveSizes(candidates) {
    var results = new Array(candidates.length);
    var cache = {};
    var cursor = 0;
    var completed = 0;

    async function worker() {
      while (true) {
        var index = cursor++;
        if (index >= candidates.length || isCancelled()) return;
        var candidate = candidates[index];
        var known = naturalSize(candidate.element, candidate.url);
        results[index] = known || await probeSize(candidate.url, cache);
        completed += 1;
        setProgress(88 + Math.round((completed / candidates.length) * 12));
      }
    }

    var workers = [];
    var count = Math.min(PROBE_CONCURRENCY, candidates.length);
    for (var i = 0; i < count; i += 1) workers.push(worker());
    return Promise.all(workers).then(function () { return results; });
  }

  async function autoScroll() {
    var started = Date.now();
    var lastHeight = 0;
    var stableRounds = 0;
    var step = Math.max(1, Math.floor(window.innerHeight / 2));

    while (!isCancelled()) {
      var elapsed = Date.now() - started;
      if (elapsed >= MAX_SCROLL_MS) break;

      window.scrollBy(0, step);
      await sleep(SCROLL_INTERVAL_MS);
      if (isCancelled()) break;

      var height = Math.max(
        document.documentElement ? document.documentElement.scrollHeight : 0,
        document.body ? document.body.scrollHeight : 0
      );
      if (height === lastHeight) {
        stableRounds += 1;
      } else {
        stableRounds = 0;
        lastHeight = height;
      }
      setProgress(Math.min(80, (elapsed / MAX_SCROLL_MS) * 80));
      if (stableRounds >= 3) break;
    }

    window.scrollTo(0, 0);
    await sleep(200);
  }

  function sendResult(callbackName, payload) {
    if (isCancelled()) return;
    try {
      var parts = String(callbackName || '').split('.');
      var target = window;
      for (var i = 0; i < parts.length; i += 1) {
        target = target ? target[parts[i]] : null;
      }
      if (typeof target === 'function') target(payload);
    } catch (error) {
      // Sonuç gönderilemezse tarama sessizce biter; kullanıcı iptal edebilir.
    }
  }

  async function run(selector, callbackName) {
    if (window.__panelCeviriCaptureRunning) return;
    window.__panelCeviriCaptureRunning = true;
    window.__panelCeviriCaptureCancelled = false;
    setProgress(0);

    try {
      await autoScroll();
      if (isCancelled()) return;

      setProgress(82);
      var roots = collectRoots(selector);
      var candidates = collectCandidates(roots);
      if (isCancelled()) return;

      if (!candidates.length) {
        setProgress(100);
        sendResult(callbackName, '[]');
        return;
      }

      setProgress(88);
      var sizes = await resolveSizes(candidates);
      if (isCancelled()) return;

      var result = [];
      for (var i = 0; i < candidates.length; i += 1) {
        var size = sizes[i] || { width: 0, height: 0 };
        if (size.width > 0 && size.height > 0 &&
            (size.width < MIN_SIZE_PX || size.height < MIN_SIZE_PX)) {
          continue;
        }
        result.push({
          url: candidates[i].url,
          type: imageType(candidates[i].url),
          width: size.width,
          height: size.height,
          index: result.length
        });
      }

      setProgress(100);
      sendResult(callbackName, JSON.stringify(result));
    } catch (error) {
      if (!isCancelled()) {
        setProgress(100);
        sendResult(callbackName, '[]');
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
      // Önceki tarama iptal ediliyor; bitince bu isteği başlat.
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
