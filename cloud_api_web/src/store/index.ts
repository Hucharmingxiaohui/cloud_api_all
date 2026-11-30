import { InjectionKey } from 'vue'
import { ActionTree, createStore, GetterTree, MutationTree, Store, StoreOptions, useStore } from 'vuex'
import { EDeviceTypeName } from '../types'
import { Device, DeviceHms, DeviceOsd, DeviceStatus, DockOsd, GatewayOsd, OSDVisible } from '../types/device'
import { getLayers } from '/@/api/layer'
import { LayerType } from '/@/types/mapLayer'
import { WaylineFile } from '/@/types/wayline'
import { DevicesCmdExecuteInfo } from '/@/types/device-cmd'
import { FlightAreaStatus } from '../api/flight-area'
import { canClearDockDrone, hasOsdData, isOsdOffline, mergeOsd } from './osd'

const initStateFunc = () => ({
  Layers: [
    {
      name: 'default',
      id: '',
      is_distributed: true,
      elements: [],
      is_check: false,
      is_select: false,
      type: 1
    },
    {
      name: 'share',
      id: '',
      is_distributed: true,
      elements: [],
      is_check: false,
      is_select: false,
      type: 2
    }
  ],
  Points: [
    {
      name: '航线名称',
      id: '',
      is_distributed: true,
      elements: [],
      is_check: false,
      is_select: false,
      type: 1,
      missionConfig: {
        finishAction: 'goHome',
        takeOffSecurityHeight: 20,
        globalTransitionalSpeed: 4,
        droneInfo: {
          droneEnumValue: 77,
          droneSubEnumValue: 0,
        },
        payloadInfo: {
          payloadEnumValue: 66,
          payloadSubEnumValue: 0,
          payloadPositionIndex: 0,
        }
      },
      folder: {
        autoFlightSpeed: 5,
        globalHeight: 90,
        gimbalPitchMode: 'usePointSetting',
        globalWaypointHeadingParam: {},
        globalWaypointTurnMode: 'toPointAndStopWithDiscontinuityCurvature'
      }
    },
  ],
  Imgs: {},
  layerBaseInfo: {} as {
    [key:string]:string
  },
  drawVisible: false,
  livestreamOthersVisible: false,
  livestreamAgoraVisible: false,
  coverMap: {} as {
    [key: string]: any[]
  },
  waylineData: {
    id: {}
  }, // 新增，用于航线跳转到航点传值
  liveStream: {
    visible: false,
    dock_sn: '',
    dorne_sn: '',
    has_drone: false
  }, // 新增，开启视频弹窗
  wsEvent: {
    mapElementCreat: {},
    mapElementUpdate: {},
    mapElementDelete: {}
  },
  deviceStatusEvent: {
    deviceOnline: {} as DeviceStatus,
    deviceOffline: {}
  },
  markerInfo: {
    coverMap: {} as {
      [sn: string]: any
    },
    pathMap: {} as {
      [sn: string]: any[]
    }
  },
  deviceState: {
    droneDockSource: {} as Record<string, string>,
    // remote controller, dock
    gatewayInfo: {} as {
      [sn: string]: GatewayOsd
    },
    // drone
    deviceInfo: {} as {
      [sn: string]: DeviceOsd
    },
    dockInfo: {} as {
      [sn: string]: DockOsd
    },
    currentSn: '',
    currentType: -1
  },
  osdVisible: { // osd 显示设备相关信息
    sn: '',
    callsign: '',
    model: '',
    visible: false,
    gateway_sn: '',
    is_dock: false,
    payloads: null
  } as OSDVisible,
  waylineInfo: {

  } as WaylineFile,
  dockInfo: {

  } as Device,
  hmsInfo: {} as {
    [sn: string]: DeviceHms[]
  },
  // 机场指令执行状态信息
  devicesCmdExecuteInfo: {
  } as DevicesCmdExecuteInfo,
  mqttState: null as any, // mqtt 实例
  clientId: '', // mqtt 连接 唯一客户端id
})

export type RootStateType = ReturnType<typeof initStateFunc>

const getters: GetterTree<RootStateType, RootStateType> = {
}
const mutations: MutationTree<RootStateType> = {
  SET_LAYER_INFO (state, info) {
    state.Layers = info
  },
  SET_WAYLINE_INFO (state, info) {
    state.waylineData.id = info
  },
  SET_LIVESTREAM_INFO (state, info) {
    state.liveStream = info
  },
  SET_POINTS (state, info) {
    state.Points = info
  },
  SET_IMGS (state, info) {
    state.Imgs = info
  },
  SET_DEVICE_INFO (state, info) {
    if (!info?.sn || !hasOsdData(info.host)) return
    if (!state.deviceState.deviceInfo[info.sn] && Object.keys(info.host || {}).length > 0) {
      console.info('[控制台OSD] 收到无人机遥测，建立快照', { droneSn: info.sn })
    }
    state.deviceState.deviceInfo[info.sn] = mergeOsd(state.deviceState.deviceInfo[info.sn], info.host)
    state.deviceState.currentSn = info.sn
    state.deviceState.currentType = EDeviceTypeName.Aircraft
  },
  SET_GATEWAY_INFO (state, info) {
    state.deviceState.gatewayInfo[info.sn] = info.host
    state.deviceState.currentSn = info.sn
    state.deviceState.currentType = EDeviceTypeName.Gateway
  },
  SET_DOCK_INFO (state, info) {
    if (!info?.sn || !hasOsdData(info.host)) {
      return
    }
    if (!state.deviceState.dockInfo[info.sn]) {
      state.deviceState.dockInfo[info.sn] = { } as DockOsd
    }
    state.deviceState.currentSn = info.sn
    state.deviceState.currentType = EDeviceTypeName.Dock
    const dock = state.deviceState.dockInfo[info.sn]
    if (info.host.mode_code !== undefined) {
      dock.basic_osd = mergeOsd(dock.basic_osd, info.host)
      // 离线是本次报文的事件，不能用合并后残留的 false 反复删除新收到的无人机遥测。
      const subDevice = info.host.sub_device
      const droneSn = subDevice?.device_sn || dock.basic_osd.sub_device?.device_sn
      if (droneSn && (subDevice?.device_online_status === true || subDevice?.device_online_status === 1)) {
        const previousDock = state.deviceState.droneDockSource[droneSn]
        if (previousDock && previousDock !== info.sn) {
          console.info('[控制台OSD] 无人机遥测来源机场切换', { droneSn, previousDock, dockSn: info.sn })
        }
        state.deviceState.droneDockSource[droneSn] = info.sn
      }
      if (droneSn && isOsdOffline(subDevice?.device_online_status) && canClearDockDrone(state.deviceState, info.sn, droneSn)) {
        if (state.deviceState.deviceInfo[droneSn]) {
          console.info('[控制台OSD] 当前来源机场明确上报子设备离线，清空无人机快照', { dockSn: info.sn, droneSn, status: subDevice.device_online_status })
        }
        delete state.deviceState.deviceInfo[droneSn]
      }
      return
    }
    if (info.host.wireless_link) {
      dock.link_osd = mergeOsd(dock.link_osd, info.host)
      return
    }
    if (info.host.job_number !== undefined) {
      dock.work_osd = mergeOsd(dock.work_osd, info.host)
    }
  },
  SET_DRAW_VISIBLE_INFO (state, bool) {
    state.drawVisible = bool
  },
  SET_LIVESTREAM_OTHERS_VISIBLE (state, bool) {
    state.livestreamOthersVisible = bool
  },
  SET_LIVESTREAM_AGORA_VISIBLE (state, bool) {
    state.livestreamAgoraVisible = bool
  },
  SET_MAP_ELEMENT_CREATE (state, info) {
    state.wsEvent.mapElementCreat = info
  },
  SET_MAP_ELEMENT_UPDATE (state, info) {
    state.wsEvent.mapElementUpdate = info
  },
  SET_MAP_ELEMENT_DELETE (state, info) {
    state.wsEvent.mapElementDelete = info
  },
  SET_DEVICE_ONLINE (state, info) {
    state.deviceStatusEvent.deviceOnline = info
  },
  SET_DEVICE_OFFLINE (state, info) {
    if (state.deviceState.deviceInfo[info.sn] || state.deviceState.dockInfo[info.sn] || state.deviceState.gatewayInfo[info.sn]) {
      console.info('[控制台OSD] 收到WS设备离线，清空对应设备快照', { sn: info.sn })
    }
    state.deviceStatusEvent.deviceOffline = info
    const droneSn = state.deviceState.dockInfo[info.sn]?.basic_osd?.sub_device?.device_sn
    if (droneSn && canClearDockDrone(state.deviceState, info.sn, droneSn)) {
      delete state.deviceState.deviceInfo[droneSn]
    }
    delete state.deviceState.droneDockSource[info.sn]
    delete state.deviceState.gatewayInfo[info.sn]
    delete state.deviceState.deviceInfo[info.sn]
    delete state.deviceState.dockInfo[info.sn]
    delete state.hmsInfo[info.sn]
    // delete state.markerInfo.coverMap[info.sn]
    // delete state.markerInfo.pathMap[info.sn]
  },
  SET_OSD_VISIBLE_INFO (state, info) {
    const payload = info?.value || info
    if (!payload) {
      return
    }
    Object.assign(state.osdVisible, payload)
  },
  SET_SELECT_WAYLINE_INFO (state, info) {
    state.waylineInfo = info
  },
  CLEAR_CONTROL_OSD (state) {
    state.deviceState = initStateFunc().deviceState
    state.osdVisible = initStateFunc().osdVisible
  },
  SET_SELECT_DOCK_INFO (state, info) {
    state.dockInfo = info
  },
  SET_DEVICE_HMS_INFO (state, info) {
    const hmsList: Array<DeviceHms> = state.hmsInfo[info.sn]
    state.hmsInfo[info.sn] = info.host.concat(hmsList ?? [])
  },
  SET_DEVICES_CMD_EXECUTE_INFO (state, info) { // 保存设备指令ws消息推送
    if (!info.sn) {
      return
    }
    if (state.devicesCmdExecuteInfo[info.sn]) {
      const index = state.devicesCmdExecuteInfo[info.sn].findIndex(cmdExecuteInfo => cmdExecuteInfo.biz_code === info.biz_code)
      if (index >= 0) {
        // 丢弃前面的消息
        if (state.devicesCmdExecuteInfo[info.sn][index].timestamp > info.timestamp) {
          return
        }
        state.devicesCmdExecuteInfo[info.sn][index] = info
      } else {
        state.devicesCmdExecuteInfo[info.sn].push(info)
      }
    } else {
      state.devicesCmdExecuteInfo[info.sn] = [info]
    }
  },
  SET_MQTT_STATE (state, mqttState) {
    state.mqttState = mqttState
  },
  SET_CLIENT_ID (state, clientId) {
    state.clientId = clientId
  },
}

const actions: ActionTree<RootStateType, RootStateType> = {
  async getAllElement ({ commit }) {
    const result = await getLayers({
      groupId: '',
      isDistributed: true
    })
    commit('SET_LAYER_INFO', result.data?.list)
    console.log(result)
  },
  updateElement ({ state }, content: {type: 'is_check' | 'is_select', id: string, bool:boolean}) {
    const key = content.id.replaceAll('resource__', '')
    const type = content.type
    const layers = state.Layers
    const layer = layers.find(item => item.id === key)
    if (layer) {
      layer[type] = content.bool
    }
  },
  setLayerInfo ({ state }, layers) {
    // const layers = state.Layers
    const obj:{
      [key:string]:string
    } = {}
    layers.forEach(layer => {
      if (layer.type === LayerType.Default) {
        obj.default = layer.id
      } else {
        if (layer.type === LayerType.Share) {
          obj.share = layer.id
        }
      }
    })
    state.layerBaseInfo = obj
    console.log('state.layerBaseInfo', state.layerBaseInfo)
  },
  getLayerInfo ({ state }, id:string) {
    return state.layerBaseInfo[id]
  }
}

const storeOptions: StoreOptions<RootStateType> = {
  state: initStateFunc,
  getters,
  mutations,
  actions
}

const rootStore = createStore(storeOptions)

export default rootStore

export const storeKey: InjectionKey<Store<RootStateType>> = Symbol('')

type AllStateStoreTypes = RootStateType & {
  // moduleName: moduleType
}

export function useMyStore<T = AllStateStoreTypes> () {
  return useStore<T>(storeKey)
}
