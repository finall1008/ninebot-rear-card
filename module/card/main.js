(function () {
  'use strict';

  var canvas = document.getElementById('rear');
  var ctx = canvas.getContext('2d');
  var W = window.CANVAS_W || 912;
  var H = window.CANVAS_H || 596;

  var PROVIDER_ID = 'ninebot_widget';
  var DEFAULT_AUTHORITY = 'dev.finall.ninebotrearcard.provider';
  var SAFE_X = 336;
  var RIGHT_X = W - 28;
  var SAFE_W = RIGHT_X - SAFE_X;

  var queued = false;
  var refreshRect = { x: RIGHT_X - 144, y: H - 84, w: 144, h: 54 };
  var activePointerId = null;
  var pointerDownX = 0;
  var pointerDownY = 0;
  var pointerPressedRefresh = false;

  var carImage = null;
  var carImageSrc = '';

  var state = {
    bound: false,
    vehicleName: '九号车辆',
    customName: '',
    showImage: true,
    batteryPercent: null,
    mileageText: null,
    isCharging: false,
    isOffline: false,
    lockState: null,
    locationText: null,
    statusText: '加载中…',
    widgetTimeText: null,
    capturedAtMs: 0,
    vehicleImageDataUrl: null,
    loading: false,
    errorText: null
  };

  function requestDraw() {
    if (queued) return;
    queued = true;
    window.requestAnimationFrame(function () {
      queued = false;
      draw();
    });
  }

  function roundedRectPath(x, y, w, h, r) {
    var radius = Math.min(r, w / 2, h / 2);
    ctx.beginPath();
    ctx.moveTo(x + radius, y);
    ctx.arcTo(x + w, y, x + w, y + h, radius);
    ctx.arcTo(x + w, y + h, x, y + h, radius);
    ctx.arcTo(x, y + h, x, y, radius);
    ctx.arcTo(x, y, x + w, y, radius);
    ctx.closePath();
  }

  function truncateText(text, maxWidth) {
    if (!text) return '';
    if (ctx.measureText(text).width <= maxWidth) return text;
    var out = text;
    while (out.length > 1 && ctx.measureText(out + '…').width > maxWidth) {
      out = out.slice(0, -1);
    }
    return out + '…';
  }

  function pad2(n) {
    return n < 10 ? '0' + n : String(n);
  }

  function formatRelativeTime(ts, widgetTimeText) {
    if (!ts || ts <= 0) {
      return widgetTimeText ? ('小组件 ' + widgetTimeText) : '尚未同步';
    }
    var diffSec = Math.floor((Date.now() - ts) / 1000);
    if (diffSec < 60 && diffSec >= 0) return '刚刚更新';
    if (diffSec < 3600 && diffSec >= 0) return Math.floor(diffSec / 60) + ' 分钟前';
    var d = new Date(ts);
    return pad2(d.getHours()) + ':' + pad2(d.getMinutes()) + ' 更新';
  }

  function syncCarImage(dataUrl) {
    if (!state.showImage || !dataUrl || typeof dataUrl !== 'string') {
      carImage = null;
      carImageSrc = '';
      return;
    }
    if (dataUrl === carImageSrc && carImage) return;
    carImageSrc = dataUrl;
    var img = new Image();
    img.onload = function () {
      if (carImageSrc === dataUrl) {
        carImage = img;
        requestDraw();
      }
    };
    img.onerror = function () {
      if (carImageSrc === dataUrl) {
        carImage = null;
        requestDraw();
      }
    };
    img.src = dataUrl;
  }

  function applySnapshot(snap, config) {
    if (config && typeof config === 'object') {
      state.customName = typeof config.customName === 'string' ? config.customName.trim() : '';
      state.showImage = config.showImage !== false;
    }
    if (!snap || typeof snap !== 'object') return;
    state.bound = snap.bound === true;
    state.vehicleName = snap.vehicleName || '九号车辆';
    state.batteryPercent = typeof snap.batteryPercent === 'number' ? snap.batteryPercent : null;
    state.mileageText = typeof snap.mileageText === 'string' && snap.mileageText ? snap.mileageText : null;
    state.isCharging = snap.isCharging === true;
    state.isOffline = snap.isOffline === true;
    state.lockState = typeof snap.lockState === 'string' ? snap.lockState : null;
    state.locationText = typeof snap.locationText === 'string' && snap.locationText ? snap.locationText : null;
    state.statusText = typeof snap.statusText === 'string' ? snap.statusText : null;
    state.widgetTimeText = typeof snap.widgetTimeText === 'string' ? snap.widgetTimeText : null;
    state.capturedAtMs = typeof snap.capturedAtMs === 'number' ? snap.capturedAtMs : 0;
    state.vehicleImageDataUrl = typeof snap.vehicleImageDataUrl === 'string' ? snap.vehicleImageDataUrl : null;
    state.errorText = null;
    syncCarImage(state.vehicleImageDataUrl);
  }

  function pickAccentColor() {
    if (state.isOffline || !state.bound) return '#64748B';
    if (state.isCharging) return '#22C55E';
    if (typeof state.batteryPercent === 'number' && state.batteryPercent <= 20) return '#F97316';
    return '#10B981';
  }

  function drawBadge(label, x, y, bg, fg) {
    ctx.save();
    ctx.font = 'bold 22px sans-serif';
    var tw = ctx.measureText(label).width;
    var bw = tw + 26;
    var bh = 38;
    roundedRectPath(x, y, bw, bh, 19);
    ctx.fillStyle = bg;
    ctx.fill();
    ctx.fillStyle = fg;
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillText(label, x + bw / 2, y + bh / 2 + 1);
    ctx.restore();
    return bw;
  }

  function draw() {
    ctx.save();
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.clearRect(0, 0, W, H);

    // Pure dark OLED-friendly background
    ctx.fillStyle = '#090C12';
    ctx.fillRect(0, 0, W, H);

    var accent = pickAccentColor();

    // Subtle panel card in right safe area (avoids left camera island)
    roundedRectPath(SAFE_X - 12, 22, SAFE_W + 18, H - 44, 32);
    ctx.fillStyle = '#121824';
    ctx.fill();
    ctx.strokeStyle = 'rgba(255,255,255,0.08)';
    ctx.lineWidth = 2;
    ctx.stroke();

    // Header: Vehicle title
    var title = state.customName || state.vehicleName || '九号车辆';
    ctx.fillStyle = '#F8FAFC';
    ctx.font = 'bold 40px sans-serif';
    ctx.textAlign = 'left';
    ctx.textBaseline = 'middle';
    ctx.fillText(truncateText(title, 290), SAFE_X + 16, 76);

    // Status pill at top-right
    var badgeText = '待绑定';
    var badgeBg = 'rgba(100,116,139,0.28)';
    var badgeFg = '#CBD5E1';
    if (state.errorText) {
      badgeText = '读取异常';
      badgeBg = 'rgba(239,68,68,0.25)';
      badgeFg = '#FCA5A5';
    } else if (!state.bound) {
      badgeText = '未绑定';
    } else if (state.isOffline) {
      badgeText = state.statusText || '离线';
      badgeBg = 'rgba(249,115,22,0.25)';
      badgeFg = '#FDBA74';
    } else if (state.isCharging) {
      badgeText = '⚡ 充电中';
      badgeBg = 'rgba(34,197,94,0.24)';
      badgeFg = '#86EFAC';
    } else if (state.lockState === 'locked') {
      badgeText = '已锁车';
      badgeBg = 'rgba(56,189,248,0.22)';
      badgeFg = '#7DD3FC';
    } else if (state.lockState === 'unlocked') {
      badgeText = '已解锁';
      badgeBg = 'rgba(250,204,21,0.22)';
      badgeFg = '#FDE047';
    } else if (state.statusText) {
      badgeText = state.statusText;
      badgeBg = 'rgba(16,185,129,0.22)';
      badgeFg = '#6EE7B7';
    }

    ctx.font = 'bold 22px sans-serif';
    var pillW = ctx.measureText(badgeText).width + 26;
    drawBadge(badgeText, RIGHT_X - pillW - 12, 57, badgeBg, badgeFg);

    // Main telemetry zone
    var hasImg = !!(state.showImage && carImage);
    var leftColX = SAFE_X + 16;
    var barWidth = hasImg ? 286 : (SAFE_W - 40);

    // Battery big number
    var pctNum = typeof state.batteryPercent === 'number' ? Math.max(0, Math.min(100, state.batteryPercent)) : null;
    ctx.fillStyle = '#FFFFFF';
    ctx.font = 'bold 116px sans-serif';
    ctx.textAlign = 'left';
    ctx.textBaseline = 'alphabetic';
    var pctStr = pctNum !== null ? String(pctNum) : '--';
    ctx.fillText(pctStr, leftColX, 248);

    var numWidth = ctx.measureText(pctStr).width;
    ctx.fillStyle = accent;
    ctx.font = 'bold 42px sans-serif';
    ctx.fillText('%', leftColX + numWidth + 8, 240);

    // Battery progress bar
    var barY = 278;
    var barH = 22;
    roundedRectPath(leftColX, barY, barWidth, barH, 11);
    ctx.fillStyle = '#243044';
    ctx.fill();

    if (pctNum !== null && pctNum > 0) {
      var fillW = Math.max(barH, Math.round(barWidth * pctNum / 100));
      roundedRectPath(leftColX, barY, fillW, barH, 11);
      ctx.fillStyle = accent;
      ctx.fill();
    }

    // Remaining mileage
    ctx.fillStyle = '#94A3B8';
    ctx.font = '24px sans-serif';
    ctx.textBaseline = 'middle';
    ctx.fillText('预计续航', leftColX, 344);

    ctx.fillStyle = '#F1F5F9';
    ctx.font = 'bold 54px sans-serif';
    var mileageLabel = state.mileageText || (state.bound ? '-- km' : '请先在九号背屏桥绑定小组件');
    if (state.bound) {
      ctx.fillText(truncateText(mileageLabel, barWidth), leftColX, 404);
    } else {
      ctx.font = '26px sans-serif';
      ctx.fillStyle = '#94A3B8';
      ctx.fillText(truncateText(mileageLabel, SAFE_W - 40), leftColX, 396);
    }

    // Secondary location / lock info
    var subInfo = state.locationText || (state.isCharging && state.lockState ? (state.lockState === 'locked' ? '车辆已锁' : '车辆未锁') : null);
    if (subInfo) {
      ctx.fillStyle = '#94A3B8';
      ctx.font = '22px sans-serif';
      ctx.fillText(truncateText(subInfo, SAFE_W - 40), leftColX, 464);
    }

    // Vehicle image on right side of panel
    if (hasImg && carImage) {
      var boxX = leftColX + barWidth + 16;
      var boxY = 136;
      var boxW = RIGHT_X - 12 - boxX;
      var boxH = 310;
      if (boxW > 60 && carImage.width > 0 && carImage.height > 0) {
        var scale = Math.min(boxW / carImage.width, boxH / carImage.height);
        var dw = carImage.width * scale;
        var dh = carImage.height * scale;
        var dx = boxX + (boxW - dw) / 2;
        var dy = boxY + (boxH - dh) / 2;
        ctx.drawImage(carImage, dx, dy, dw, dh);
      }
    }

    // Divider line
    ctx.strokeStyle = 'rgba(255,255,255,0.08)';
    ctx.lineWidth = 1.5;
    ctx.beginPath();
    ctx.moveTo(leftColX, H - 102);
    ctx.lineTo(RIGHT_X - 14, H - 102);
    ctx.stroke();

    // Footer: update time / error notice
    var footText = state.loading
      ? '正在刷新九号状态…'
      : (state.errorText || formatRelativeTime(state.capturedAtMs, state.widgetTimeText));
    ctx.fillStyle = state.errorText ? '#FCA5A5' : '#94A3B8';
    ctx.font = '24px sans-serif';
    ctx.textAlign = 'left';
    ctx.textBaseline = 'middle';
    ctx.fillText(truncateText(footText, refreshRect.x - leftColX - 16), leftColX, H - 57);

    // Refresh button
    roundedRectPath(refreshRect.x, refreshRect.y, refreshRect.w, refreshRect.h, 27);
    ctx.fillStyle = pointerPressedRefresh
      ? '#2563EB'
      : (state.loading ? '#334155' : '#1E293B');
    ctx.fill();
    ctx.strokeStyle = 'rgba(255,255,255,0.14)';
    ctx.lineWidth = 1.5;
    ctx.stroke();

    ctx.fillStyle = '#F8FAFC';
    ctx.font = 'bold 24px sans-serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillText(state.loading ? '刷新中' : '刷新', refreshRect.x + refreshRect.w / 2, refreshRect.y + refreshRect.h / 2 + 1);

    ctx.restore();
  }

  function toCanvas(e) {
    var rect = canvas.getBoundingClientRect();
    return {
      x: (e.clientX - (rect.left || 0)) * W / (rect.width || W),
      y: (e.clientY - (rect.top || 0)) * H / (rect.height || H)
    };
  }

  function hitRefresh(pt) {
    return pt.x >= refreshRect.x - 10 &&
      pt.x <= refreshRect.x + refreshRect.w + 10 &&
      pt.y >= refreshRect.y - 10 &&
      pt.y <= refreshRect.y + refreshRect.h + 10;
  }

  async function resolveAuthority() {
    var list = await bridge.provider.list();
    if (Array.isArray(list)) {
      for (var i = 0; i < list.length; i++) {
        if (list[i] && list[i].providerId === PROVIDER_ID) {
          return list[i].authority;
        }
      }
      for (var j = 0; j < list.length; j++) {
        if (list[j] && list[j].authority === DEFAULT_AUTHORITY) {
          return list[j].authority;
        }
      }
    }
    return null;
  }

  function buildPersistedSnapshot() {
    return {
      bound: state.bound,
      vehicleName: state.vehicleName,
      customName: state.customName,
      showImage: state.showImage,
      batteryPercent: state.batteryPercent,
      mileageText: state.mileageText,
      isCharging: state.isCharging,
      isOffline: state.isOffline,
      lockState: state.lockState,
      locationText: state.locationText,
      statusText: state.statusText,
      widgetTimeText: state.widgetTimeText,
      capturedAtMs: state.capturedAtMs,
      vehicleImageDataUrl: state.showImage ? state.vehicleImageDataUrl : null
    };
  }

  async function fetchFromProvider(forceRefresh) {
    if (typeof bridge === 'undefined' || !bridge.provider) {
      state.errorText = '桥接 provider 接口不可用';
      requestDraw();
      return;
    }
    if (state.loading) return;
    state.loading = true;
    state.errorText = null;
    requestDraw();

    try {
      var config = await bridge.config.get();
      var authority = await resolveAuthority();
      if (!authority) {
        state.bound = false;
        state.errorText = '未安装「九号背屏桥」应用';
        state.loading = false;
        requestDraw();
        return;
      }
      var method = forceRefresh ? 'refresh' : 'get_snapshot';
      var data = await bridge.provider.call({
        authority: authority,
        method: method,
        payload: { forceRefresh: !!forceRefresh, waitTimeoutMs: 5000 },
        timeoutMs: 12000
      });
      applySnapshot(data, config);
      state.loading = false;
      requestDraw();
      await bridge.card.saveSnapshot(buildPersistedSnapshot());
    } catch (err) {
      state.loading = false;
      state.errorText = (err && err.message) ? err.message : '读取失败';
      bridge.log.error('拉取九号车辆快照失败: ' + state.errorText);
      requestDraw();
    }
  }

  function onPointerDown(e) {
    if (activePointerId !== null) return;
    var pt = toCanvas(e);
    activePointerId = e.pointerId;
    pointerDownX = pt.x;
    pointerDownY = pt.y;
    pointerPressedRefresh = hitRefresh(pt);
    if (pointerPressedRefresh) requestDraw();
  }

  function onPointerMove(e) {
    if (activePointerId !== e.pointerId) return;
    var pt = toCanvas(e);
    if (Math.abs(pt.x - pointerDownX) > 16 || Math.abs(pt.y - pointerDownY) > 16) {
      if (pointerPressedRefresh) {
        pointerPressedRefresh = false;
        requestDraw();
      }
    }
  }

  function onPointerUp(e) {
    if (activePointerId !== e.pointerId) return;
    var pt = toCanvas(e);
    var shouldTrigger = pointerPressedRefresh &&
      Math.abs(pt.x - pointerDownX) <= 16 &&
      Math.abs(pt.y - pointerDownY) <= 16 &&
      hitRefresh(pt);
    activePointerId = null;
    pointerPressedRefresh = false;
    requestDraw();
    if (shouldTrigger) {
      fetchFromProvider(true);
    }
  }

  function onPointerCancel(e) {
    if (activePointerId !== e.pointerId) return;
    activePointerId = null;
    pointerPressedRefresh = false;
    requestDraw();
  }

  canvas.addEventListener('pointerdown', onPointerDown);
  canvas.addEventListener('pointermove', onPointerMove);
  canvas.addEventListener('pointerup', onPointerUp);
  canvas.addEventListener('pointercancel', onPointerCancel);

  // 息屏常显首帧：在任何 await 之前同步读取快照并立即绘制
  if (typeof bridge !== 'undefined' && bridge.card) {
    var cached = bridge.card.readSnapshot();
    if (cached && typeof cached === 'object') {
      applySnapshot(cached, cached);
      draw();
    }
    bridge.config.onChange(function () { fetchFromProvider(false); });
    bridge.card.onRefresh(function () { fetchFromProvider(false); });
  }

  fetchFromProvider(false);
  requestDraw();
})();
