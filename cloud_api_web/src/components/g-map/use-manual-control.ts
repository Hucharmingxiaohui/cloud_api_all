import {
  ref,
  onUnmounted,
  watch,
  Ref,
} from 'vue'
import { message } from 'ant-design-vue'
import {
  DRC_METHOD,
  StickControlProtocol,
} from '/@/types/drc'
import { DeviceTopicInfo, DrcMqttPublisher } from './use-mqtt'

export enum KeyCode {
  KEY_W = 'KeyW',
  KEY_A = 'KeyA',
  KEY_S = 'KeyS',
  KEY_D = 'KeyD',
  KEY_Q = 'KeyQ',
  KEY_E = 'KeyE',
  ARROW_UP = 'ArrowUp',
  ARROW_DOWN = 'ArrowDown',
}

const STICK_CENTER = 1024
// Keyboard input has no proportional travel; keep each press below full throw.
// Use a moderate throw so short presses produce a useful response without
// reaching the protocol limits (364..1684).
const STICK_KEY_OFFSET = 320
const PUBLISH_INTERVAL = 100

export function useManualControl (
  deviceTopicInfo: DeviceTopicInfo,
  isCurrentFlightController: Ref<boolean>,
  mqttHooks: DrcMqttPublisher
) {
  const activeCodeKey = ref(null) as Ref<KeyCode | null>
  const pressedKeys = new Set<KeyCode>()
  let publishInterval: ReturnType<typeof setInterval> | undefined
  let seq = 1
  let listenersActive = false

  function neutralStickData (): StickControlProtocol {
    return {
      roll: STICK_CENTER,
      pitch: STICK_CENTER,
      throttle: STICK_CENTER,
      yaw: STICK_CENTER,
    }
  }

  function publish (data: StickControlProtocol) {
    mqttHooks.publishMqtt(deviceTopicInfo.pubTopic, {
      method: DRC_METHOD.STICK_CONTROL,
      seq: seq++,
      data,
    }, { qos: 0 })
  }

  function canControl () {
    return isCurrentFlightController.value && mqttHooks.mqttState.value && deviceTopicInfo.pubTopic && deviceTopicInfo.subTopic
  }

  function stopPublishing (sendNeutral = true) {
    const wasPublishing = publishInterval !== undefined
    if (publishInterval !== undefined) {
      clearInterval(publishInterval)
      publishInterval = undefined
    }
    pressedKeys.clear()
    activeCodeKey.value = null
    // Losing flight-control ownership must still release the last stick value while
    // the publish topic is available. Once the topic is cleared, no safe packet can
    // be sent and the device-side timeout remains the fallback.
    if (sendNeutral && wasPublishing && deviceTopicInfo.pubTopic) publish(neutralStickData())
  }

  function getAxisValue (negativeKey: KeyCode, positiveKey: KeyCode): number {
    const negative = pressedKeys.has(negativeKey)
    const positive = pressedKeys.has(positiveKey)
    if (negative === positive) return STICK_CENTER
    return STICK_CENTER + (negative ? -STICK_KEY_OFFSET : STICK_KEY_OFFSET)
  }

  function getStickData (): StickControlProtocol {
    return {
      roll: getAxisValue(KeyCode.KEY_A, KeyCode.KEY_D),
      pitch: getAxisValue(KeyCode.KEY_S, KeyCode.KEY_W),
      throttle: getAxisValue(KeyCode.ARROW_DOWN, KeyCode.ARROW_UP),
      yaw: getAxisValue(KeyCode.KEY_Q, KeyCode.KEY_E),
    }
  }

  function handleKeyup (keyCode: KeyCode) {
    if (!canControl()) {
      message.error('请确保已经建立DRC链路')
      return
    }
    if (pressedKeys.has(keyCode) || !Object.values(KeyCode).includes(keyCode)) return
    pressedKeys.add(keyCode)
    activeCodeKey.value = keyCode
    if (publishInterval === undefined) {
      publishInterval = setInterval(() => {
        if (canControl()) publish(getStickData())
        else stopPublishing()
      }, PUBLISH_INTERVAL)
    }
  }

  function resetControlState () {
    stopPublishing()
  }

  function onKeyup (e: KeyboardEvent) {
    const keyCode = e.code as KeyCode
    if (!pressedKeys.delete(keyCode)) return
    if (pressedKeys.size === 0) {
      resetControlState()
    } else if (activeCodeKey.value === keyCode) {
      activeCodeKey.value = Array.from(pressedKeys).pop() ?? null
    }
  }

  function onKeydown (e: KeyboardEvent) {
    if (e.defaultPrevented || e.repeat || e.altKey || e.ctrlKey || e.metaKey ||
      (e.target instanceof HTMLElement && (e.target.isContentEditable || e.target.closest('input, textarea, select')))) return
    handleKeyup(e.code as KeyCode)
  }

  function startKeyboardManualControl () {
    if (listenersActive) return
    window.addEventListener('keydown', onKeydown)
    window.addEventListener('keyup', onKeyup)
    window.addEventListener('blur', resetControlState)
    window.addEventListener('mouseup', resetControlState, true)
    listenersActive = true
  }

  function closeKeyboardManualControl () {
    if (!listenersActive) return
    window.removeEventListener('keydown', onKeydown)
    window.removeEventListener('keyup', onKeyup)
    window.removeEventListener('blur', resetControlState)
    window.removeEventListener('mouseup', resetControlState, true)
    listenersActive = false
  }

  watch(
    [isCurrentFlightController, () => deviceTopicInfo.pubTopic, () => deviceTopicInfo.subTopic, () => mqttHooks.mqttState.value],
    ([, pubTopic, subTopic, client], [, previousPubTopic, previousSubTopic, previousClient]) => {
      if (pubTopic !== previousPubTopic || client !== previousClient) {
        stopPublishing(false)
        seq = 1
      } else if (subTopic !== previousSubTopic) {
        stopPublishing()
      }
      if (!canControl()) {
        stopPublishing()
        closeKeyboardManualControl()
        return
      }
      startKeyboardManualControl()
    },
    // The callers assign both topics synchronously; check the pair after those writes.
    { immediate: true, flush: 'pre' }
  )

  onUnmounted(() => {
    resetControlState()
    closeKeyboardManualControl()
  })

  function publishWithoutData (method: DRC_METHOD) {
    stopPublishing(false)
    if (!deviceTopicInfo.pubTopic) {
      message.error('请确保已经建立DRC链路')
      return
    }
    mqttHooks.publishMqtt(deviceTopicInfo.pubTopic, { method, seq: seq++, data: {} }, { qos: 1 })
  }

  const handleEmergencyStop = () => publishWithoutData(DRC_METHOD.DRONE_EMERGENCY_STOP)
  const handleEmergencyLanding = () => publishWithoutData(DRC_METHOD.DRC_EMERGENCY_LANDING)
  const handleForceLanding = () => publishWithoutData(DRC_METHOD.DRC_FORCE_LANDING)
  const handleCancelLanding = handleEmergencyStop

  return {
    activeCodeKey,
    handleKeyup,
    handleEmergencyStop,
    handleEmergencyLanding,
    handleForceLanding,
    handleCancelLanding,
    resetControlState,
  }
}
