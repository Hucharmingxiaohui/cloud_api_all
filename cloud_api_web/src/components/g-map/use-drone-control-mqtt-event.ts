import { ref, onMounted, onBeforeUnmount } from 'vue'
import EventBus from '/@/event-bus/'
import {
  DRC_METHOD,
  DRCHsiInfo,
  DRCOsdInfo,
  DRCDelayTimeInfo,
  DrcResponseInfo,
  DrcDroneStatePush,
} from '/@/types/drc'

export function useDroneControlMqttEvent (sn: string) {
  const drcInfo = ref('')
  const hsiInfo = ref('')
  const osdInfo = ref('')
  const delayInfo = ref('')
  const errorInfo = ref('')
  const landingState = ref<DrcDroneStatePush | null>(null)
  const landingInfo = ref('')
  const landingResult = ref('')

  function handleHsiInfo (data: DRCHsiInfo) {
    hsiInfo.value = `method: ${DRC_METHOD.HSI_INFO_PUSH}\r\n ${JSON.stringify(data)}\r\n `
  }

  function handleOsdInfo (data: DRCOsdInfo) {
    osdInfo.value = `method: ${DRC_METHOD.OSD_INFO_PUSH}\r\n ${JSON.stringify(data)}\r\n `
  }

  function handleDelayTimeInfo (data: DRCDelayTimeInfo) {
    delayInfo.value = `method: ${DRC_METHOD.DELAY_TIME_INFO_PUSH}\r\n ${JSON.stringify(data)}\r\n `
  }

  function handleDroneControlErrorInfo (data: DrcResponseInfo) {
    if (!data.result) {
      return
    }
    errorInfo.value = `Drc error code: ${data.result}, seq: ${data.output?.seq}`
  }

  function handleDroneControlMqttEvent (payload: any) {
    if (!payload || !payload.method) {
      return
    }

    switch (payload.method) {
      case DRC_METHOD.HSI_INFO_PUSH: {
        handleHsiInfo(payload.data)
        break
      }
      case DRC_METHOD.OSD_INFO_PUSH: {
        handleOsdInfo(payload.data)
        break
      }
      case DRC_METHOD.DELAY_TIME_INFO_PUSH: {
        handleDelayTimeInfo(payload.data)
        break
      }
      case DRC_METHOD.DRONE_EMERGENCY_STOP:
      case DRC_METHOD.DRC_EMERGENCY_LANDING:
      case DRC_METHOD.DRC_FORCE_LANDING: {
        const data = payload.data as DrcResponseInfo | undefined
        if (typeof data?.result === 'number') {
          const seq = data.output?.seq ?? payload.seq
          landingResult.value = `method: ${payload.method}, result: ${data.result}${seq == null ? '' : `, seq: ${seq}`}\r\n `
          handleDroneControlErrorInfo(data)
        }
        break
      }
      case DRC_METHOD.DRONE_CONTROL: {
        handleDroneControlErrorInfo(payload.data)
        break
      }
      case DRC_METHOD.DRC_DRONE_STATE_PUSH: {
        landingState.value = payload.data
        const modeCode = payload.data?.mode_code
        const mode = modeCode === 10 ? '自动降落' : modeCode === 11 ? '强制降落' : modeCode === 12 ? '三桨叶降落' : '降落状态'
        landingInfo.value = `${mode} (mode_code: ${modeCode ?? 'unknown'})\r\n ${JSON.stringify(payload.data)}\r\n `
        break
      }
    }
    drcInfo.value = landingInfo.value + landingResult.value + hsiInfo.value + osdInfo.value + delayInfo.value
  }

  onMounted(() => {
    EventBus.on('droneControlMqttInfo', handleDroneControlMqttEvent)
  })

  onBeforeUnmount(() => {
    EventBus.off('droneControlMqttInfo', handleDroneControlMqttEvent)
  })

  return {
    drcInfo: drcInfo,
    errorInfo: errorInfo,
    landingState,
    landingInfo
  }
}
