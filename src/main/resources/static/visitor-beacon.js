(function () {
  'use strict';

  function fnv1a(str, seed) {
    var h = seed >>> 0;
    for (var i = 0; i < str.length; i++) {
      h ^= str.charCodeAt(i);
      h = Math.imul(h, 0x01000193) >>> 0;
    }
    return h;
  }

  function hex8(n) {
    return ('00000000' + (n >>> 0).toString(16)).slice(-8);
  }

  function canvasSig() {
    try {
      var c = document.createElement('canvas');
      c.width = 160;
      c.height = 32;
      var ctx = c.getContext('2d');
      if (!ctx) return '';
      ctx.textBaseline = 'top';
      ctx.font = '14px sans-serif';
      ctx.fillStyle = '#1b4332';
      ctx.fillRect(4, 4, 48, 20);
      ctx.fillStyle = '#7dd9a6';
      ctx.fillText('vl-fp-1.1', 8, 8);
      return c.toDataURL();
    } catch (e) {
      return '';
    }
  }

  function webglSig() {
    try {
      var c = document.createElement('canvas');
      var gl = c.getContext('webgl') || c.getContext('experimental-webgl');
      if (!gl) return '';
      var dbg = gl.getExtension('WEBGL_debug_renderer_info');
      if (dbg) {
        return String(gl.getParameter(dbg.UNMASKED_RENDERER_WEBGL) || '');
      }
      return String(gl.getParameter(gl.RENDERER) || '');
    } catch (e) {
      return '';
    }
  }

  function computeVisitorId() {
    try {
      var cached = window.localStorage.getItem('vl_vid');
      if (cached && /^v-[0-9a-f]{12}$/.test(cached)) {
        return cached;
      }
    } catch (e) {}

    var parts = [
      screen.width + 'x' + screen.height + 'x' + (screen.colorDepth || 0),
      window.devicePixelRatio || 1,
      Intl && Intl.DateTimeFormat ? Intl.DateTimeFormat().resolvedOptions().timeZone || '' : '',
      navigator.language || '',
      navigator.hardwareConcurrency || 0,
      navigator.deviceMemory || 0,
      navigator.maxTouchPoints || 0,
      navigator.platform || '',
      canvasSig(),
      webglSig()
    ].join('|');

    var h1 = hex8(fnv1a(parts, 0x811c9dc5));
    var h2 = hex8(fnv1a(parts + '#2', 0x9e3779b9));
    var vid = 'v-' + (h1 + h2).slice(0, 12);

    try {
      window.localStorage.setItem('vl_vid', vid);
    } catch (e) {}
    return vid;
  }

  function writeCookie(vid) {
    try {
      document.cookie = 'vl_vid=' + vid + '; Path=/; Max-Age=31536000; SameSite=Lax';
    } catch (e) {}
  }

  function shouldSend(path) {
    try {
      var raw = window.sessionStorage.getItem('vl_bcn');
      var map = raw ? JSON.parse(raw) : {};
      var now = Date.now();
      if (map[path] && now - map[path] < 30000) {
        return false;
      }
      map[path] = now;
      window.sessionStorage.setItem('vl_bcn', JSON.stringify(map));
    } catch (e) {}
    return true;
  }

  function showBlockedPage() {
    try {
      window.sessionStorage.removeItem('vl_bcn');
    } catch (e) {}
    try {
      document.title = '403 Forbidden';
      if (document.body) {
        document.body.innerHTML =
          '<div style="font-family:sans-serif;text-align:center;padding:80px 20px;color:#333;background:#fff;min-height:100vh;box-sizing:border-box;">' +
          '<h1 style="margin:0 0 12px;font-size:28px;">403 Forbidden</h1>' +
          '<p style="margin:0;color:#666;">您的设备已被管理员禁止访问。</p>' +
          '</div>';
      }
    } catch (e) {}
  }

  function sendBeacon(vid, hints) {
    var path = window.location.pathname || '/';
    if (!shouldSend(path)) return;

    var params = new URLSearchParams();
    params.set('vid', vid);
    params.set('path', path);
    if (hints && hints.model) params.set('m', hints.model);
    if (hints && hints.platform) params.set('p', hints.platform);
    if (hints && hints.platformVersion) params.set('pv', hints.platformVersion);
    if (typeof screen !== 'undefined' && screen.width && screen.height) {
      params.set('sc', screen.width + 'x' + screen.height);
    }

    try {
      fetch('/visitor-logs/beacon?' + params.toString(), {
        method: 'GET',
        credentials: 'same-origin',
        keepalive: true
      })
        .then(function (res) {
          if (res && res.status === 403) {
            showBlockedPage();
          }
        })
        .catch(function () {});
    } catch (e) {}
  }

  var vid = computeVisitorId();
  writeCookie(vid);

  if (navigator.userAgentData && typeof navigator.userAgentData.getHighEntropyValues === 'function') {
    navigator.userAgentData
      .getHighEntropyValues(['model', 'platform', 'platformVersion'])
      .then(function (values) {
        sendBeacon(vid, {
          model: values.model || '',
          platform: values.platform || navigator.userAgentData.platform || '',
          platformVersion: values.platformVersion || ''
        });
      })
      .catch(function () {
        sendBeacon(vid, null);
      });
  } else {
    sendBeacon(vid, null);
  }
})();
