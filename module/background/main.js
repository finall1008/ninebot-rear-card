const PROVIDER_ID = 'ninebot_widget';
const DEFAULT_AUTHORITY = 'dev.finall.ninebotrearcard.provider';

async function resolveAuthority() {
  const list = await bridge.provider.list();
  if (!Array.isArray(list)) return null;
  for (const item of list) {
    if (item && item.providerId === PROVIDER_ID) return item.authority;
  }
  for (const item of list) {
    if (item && item.authority === DEFAULT_AUTHORITY) return item.authority;
  }
  return null;
}

async function refresh(ctx) {
  const fromPush = !!(ctx && ctx.trigger === 'provider_updated');
  const pushedAuthority = ctx && typeof ctx.authority === 'string' ? ctx.authority.trim() : '';
  const authority = await resolveAuthority();
  if (fromPush && pushedAuthority && pushedAuthority !== authority) {
    return;
  }
  if (!authority) {
    throw new Error('未发现九号背屏桥数据提供方，请先安装并打开「九号背屏桥」');
  }

  const config = (await bridge.config.get()) || {};
  // 若是由 Provider 主动推送唤醒，直接读取已更新好的快照，避免二次触发循环
  const forceRefresh = !fromPush && config.backgroundForceRefresh !== false;
  const method = forceRefresh ? 'refresh' : 'get_snapshot';

  const data = await bridge.provider.call({
    authority,
    method,
    payload: { forceRefresh, waitTimeoutMs: 5000 },
    timeoutMs: 12000
  });

  const showImage = config.showImage !== false;
  const snapshot = {
    bound: !!(data && data.bound),
    vehicleName: (data && data.vehicleName) || '九号车辆',
    customName: typeof config.customName === 'string' ? config.customName.trim() : '',
    showImage,
    batteryPercent: data && typeof data.batteryPercent === 'number' ? data.batteryPercent : null,
    mileageText: data && typeof data.mileageText === 'string' ? data.mileageText : null,
    isCharging: !!(data && data.isCharging),
    isOffline: !!(data && data.isOffline),
    lockState: data && typeof data.lockState === 'string' ? data.lockState : null,
    locationText: data && typeof data.locationText === 'string' ? data.locationText : null,
    statusText: data && typeof data.statusText === 'string' ? data.statusText : null,
    widgetTimeText: data && typeof data.widgetTimeText === 'string' ? data.widgetTimeText : null,
    capturedAtMs: data && typeof data.capturedAtMs === 'number' ? data.capturedAtMs : Date.now(),
    vehicleImageDataUrl: showImage && data && typeof data.vehicleImageDataUrl === 'string'
      ? data.vehicleImageDataUrl
      : null
  };

  await bridge.card.saveSnapshot(snapshot);
  bridge.log.info(
    '已更新九号背屏快照: ' +
      snapshot.vehicleName +
      ' ' +
      (snapshot.batteryPercent !== null ? snapshot.batteryPercent + '%' : '--') +
      ' ' +
      (snapshot.mileageText || '--')
  );
}
