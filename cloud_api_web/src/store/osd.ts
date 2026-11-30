import type { RootStateType } from './index'

export function isOsdOffline (status: unknown): boolean {
  return status === false || status === 0
}

export function hasOsdData (value: unknown): boolean {
  if (value === undefined || value === null || value === '') return false
  if (Array.isArray(value)) return true
  if (typeof value === 'object') return Object.values(value).some(hasOsdData)
  return true
}

// 只有明确接管过该无人机的新机场，才能阻止旧机场的离线消息清空快照。
export function canClearDockDrone (state: RootStateType['deviceState'], dockSn: string, droneSn: string): boolean {
  return !state.droneDockSource[droneSn] || state.droneDockSource[droneSn] === dockSn
}

// OSD 是增量上报；空值不覆盖已上报值，0/false 和显式空数组仍是有效更新。
export function mergeOsd<T> (previous: T, incoming: T): T {
  const result = { ...previous } as any
  Object.entries(incoming || {}).forEach(([key, value]) => {
    if (value === undefined || value === null || value === '') return
    if (typeof value === 'object' && !Array.isArray(value)) {
      const old = result[key]
      const changedDevice = 'device_sn' in value && value.device_sn && value.device_sn !== old?.device_sn
      result[key] = mergeOsd(changedDevice ? {} : old || {}, value)
    } else {
      result[key] = value
    }
  })
  return result
}

// 只按当前选择设备取快照，不使用最后一包消息的 SN/类型决定面板内容。
export function selectControlOsd (state: RootStateType['deviceState'], selected: RootStateType['osdVisible']) {
  const gatewaySn = selected.gateway_sn
  const dock = state.dockInfo[gatewaySn]
  const subDevice = dock?.basic_osd?.sub_device
  const droneSn = selected.is_dock ? subDevice?.device_sn : selected.sn
  return {
    gateway: state.gatewayInfo[gatewaySn],
    dock,
    // 明确离线时 mutation 已删除快照；新的真实无人机 OSD 不应被机场缓存的旧离线标记屏蔽。
    device: state.deviceInfo[droneSn || '']
  }
}
