
import {
  markRaw,
  watch,
  computed,
  onUnmounted,
} from 'vue'
import { useMyStore } from '/@/store'
import { postDrc } from '/@/api/drc'
import {
  UranusMqtt,
} from '/@/mqtt'

type StatusOptions = {
  status: 'close' | 'open' | 'error';
}

// Map and device panels can be mounted together and share the Vuex connection.
let consumers = 0
let client: UranusMqtt | null = null
let connecting = false
let generation = 0
const demands = new Set<number>()
let nextDemandId = 0

export function useConnectMqtt (always = false, lazy = false) {
  const store = useMyStore()
  const dockOsdVisible = computed(() => {
    return Boolean(store.state.osdVisible?.visible && store.state.osdVisible.is_dock)
  })
  const demandId = ++nextDemandId
  const demand = computed(() => always || dockOsdVisible.value)
  consumers++

  function hasDemand () {
    return demands.size > 0
  }

  function disconnect () {
    generation++
    connecting = false
    const previous = client
    client = null
    if (previous && store.state.mqttState === previous) {
      store.commit('SET_CLIENT_ID', '')
      store.commit('SET_MQTT_STATE', null)
    }
    previous?.destroyed()
  }

  async function connectMqtt () {
    connecting = true
    const attempt = ++generation
    try {
      const result = await postDrc({})
      if (generation !== attempt || !hasDemand()) return
      if (result?.code !== 0 || !result.data) return
      const { address, client_id, username, password, expire_time } = result.data
      if (!Number.isFinite(expire_time) || expire_time <= Math.floor(Date.now() / 1000)) {
        return
      }
      const next = markRaw(new UranusMqtt(address, {
        clientId: client_id, username, password, reconnectPeriod: 0, queueQoSZero: false,
      }))
      client = next
      next.on('onStatus', ({ status }: StatusOptions) => {
        if (client !== next) return
        if (status === 'open' && expire_time > Math.floor(Date.now() / 1000)) {
          store.commit('SET_MQTT_STATE', next)
          store.commit('SET_CLIENT_ID', client_id)
        } else {
          disconnect()
        }
      })
      next.initMqtt()
    } catch {
      if (generation !== attempt) return
      disconnect()
    } finally {
      if (generation === attempt) connecting = false
    }
  }

  watch(() => demand.value, async (visible) => {
    if (visible) {
      demands.add(demandId)
      if (!lazy && !client && !connecting) await connectMqtt()
    } else {
      demands.delete(demandId)
    }
    if (!hasDemand() && (client || connecting)) {
      disconnect()
    }
  }, { immediate: true })

  onUnmounted(() => {
    demands.delete(demandId)
    if (--consumers === 0) disconnect()
    else if (!hasDemand() && (client || connecting)) disconnect()
  })

  async function ensureConnected () {
    if (!demands.has(demandId)) return ''
    if (!client && !connecting) connectMqtt()
    const deadline = Date.now() + 12000
    while (demands.has(demandId) && Date.now() < deadline) {
      if (store.state.clientId) return store.state.clientId
      if (!client && !connecting) break
      await new Promise(resolve => window.setTimeout(resolve, 100))
    }
    return ''
  }

  return { ensureConnected }
}
