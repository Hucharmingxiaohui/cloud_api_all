<template>

  <div style="position: relative; width: 100%; height: 100%;">
    <video ref="videoRef" autoplay muted playsinline controls :style="{ width: '100%', height: '100%' }" @playing="onPlaying"></video>
    <div v-if="!isPlay" class="live-error">
      <span>{{ !droneReady ? '等待无人机开机并上报状态' : liveError || '正在等待无人机视频' }}</span>
      <button v-if="droneReady && liveError" type="button" @click="getcameraInfo">重试</button>
    </div>
    <div style="position: absolute; left: 10px; top: 10px;">
      <el-select v-model="lensSelected" placeholder="镜头切换" size="large" class="select-operation" :teleported='false' :disabled="!!liveError || liveLoading || !isStartSteam" @change="onSwitch">
        <el-option v-for="item in lensOption" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
    </div>
  </div>
</template>

<script lang="ts" setup>
import { message } from 'ant-design-vue'
import { onMounted, defineProps, defineExpose, nextTick, reactive, ref, onUnmounted, watch, computed } from 'vue'
import { DeviceInfoType } from '/@/types/device'
import { CURRENT_CONFIG as config } from '/@/api/http/config'
import { getImageUrl } from '/@/common/url'
import { changeLivestreamLens, getLiveCapacity, setLivestreamQuality, startLivestream, stopLivestream } from '/@/api/manage'
import { getRoot } from '/@/root'
import { useMyStore } from '/@/store'
import jswebrtc from '/@/vendors/jswebrtc.min.js'
import srs from '/@/vendors/srs.sdk.js'
import flvjs from 'flv.js'
import { canPlayDroneLive, createDroneLivePlayer } from '../utils/drone-live-whep'
import { resolveLiveVideoSource } from '/@/components/livestream/use-live-video-source'
const store = useMyStore()
const props = defineProps<{
  sn: string,
  deviceInfo: DeviceInfoType,
}>()
// flV视频流播放

const root = getRoot()

interface SelectOption {
  value: any,
  label: string,
  more?: any
}

const lensOption: SelectOption[] = [
  {
    value: 'normal',
    label: '普通'
  },
  {
    value: 'wide',
    label: '广角'
  },
  {
    value: 'zoom',
    label: '变焦'
  },
  {
    value: 'ir',
    label: '红外'
  }
]
// 需要传递参数
const osdVisible = computed(() => {
  return store.state.osdVisible || { sn: '' }
})
const device_sn = ref(props.sn)
const videowebrtc = ref(null)
const livestreamSource = ref()
const droneList = ref()
const cameraList = ref()
const videoList = ref()
const droneSelected = ref()
const cameraSelected = ref()
const videoSelected = ref()
const claritySelected = ref()
const videoId = ref()
const liveState = ref<boolean>(false)
const livetypeSelected = ref()
const rtspData = ref()
const lensList = ref<string[]>([])
const lensSelected = ref<String>()
const isDockLive = ref(false)
const nonSwitchable = 'normal'
const webrtc: any = null
const flvURL = ref()
const liveError = ref('')
const liveLoading = ref(false)

cameraSelected.value = '99-0-0'
const flvPlayer: any = ref() // flv 参数声明
const videoRef = ref<HTMLVideoElement | null>(null)
let retryTimer: number | undefined
let firstFrameTimer: number | undefined
let generation = 0
let playbackRetries = 0
const droneReady = computed(() => Boolean(props.sn && props.deviceInfo?.device))
let startingStreamKey = ''
let activeStreamKey = ''

const isPlay = ref(false)
const isStartSteam = ref(false)
onMounted(() => {
  if (droneReady.value) getcameraInfo()
})

watch([() => props.sn, droneReady], ([sn, ready]) => {
  generation++
  destroyFlv()
  startingStreamKey = ''
  activeStreamKey = ''
  device_sn.value = sn
  isStartSteam.value = false
  isPlay.value = false
  liveError.value = ''
  liveLoading.value = false
  if (ready) getcameraInfo()
})

/* 请求后端相机信息
*
*/
const timestamp = new Date().getTime().toString()
const liveURL = config.rtcURL
livetypeSelected.value = 4
claritySelected.value = 2
async function getcameraInfo () {
  if (!droneReady.value || liveLoading.value) return
  const attempt = generation
  playbackRetries = 0
  const source = await resolveLiveVideoSource({
    role: 'drone',
    sn: props.sn,
    deviceInfo: props.deviceInfo,
    flvBaseUrl: config.flvURL
  })
  if (attempt !== generation || !source) return
  device_sn.value = source.deviceSn
  droneSelected.value = source.deviceSn
  cameraSelected.value = source.cameraIndex
  videoId.value = source.videoId
  flvURL.value = source.flvUrl
  liveError.value = ''
  getLiveHttp(getStreamKey())
}

function getStreamKey () {
  if (!device_sn.value || !cameraSelected.value || !videoId.value) return ''
  return `${device_sn.value}/${cameraSelected.value}/${videoId.value}`
}

/* 请求后端获取视频流地址
*
*/
async function getLiveHttp (streamKey = getStreamKey()) {
  const attempt = generation
  try {
    if (!videoId.value || !device_sn.value) return
    if (streamKey && (streamKey === startingStreamKey || (streamKey === activeStreamKey && flvPlayer.value))) return
    startingStreamKey = streamKey
    liveLoading.value = true
    liveError.value = ''
    destroyFlv()
    const res = await startLivestream({
      url: liveURL,
      video_id: videoId.value,
      url_type: livetypeSelected.value,
      video_quality: claritySelected.value
    })
    if (attempt !== generation) return
    if (res.code === 0) {
      const whepUrl = res.data.url
      const urlObj = new URL(whepUrl, window.location.href)
      const streamName = urlObj.searchParams.get('stream') ||
        urlObj.pathname.match(/\/live\/([^/?#]+?)(?:\.flv)?$/i)?.[1]
      if (!streamName) throw new Error('直播响应缺少流名称')
      const decodedStreamName = decodeURIComponent(streamName)
      const flvFileName = decodedStreamName.endsWith('.flv') ? decodedStreamName : `${decodedStreamName}.flv`
      flvURL.value = getImageUrl(config.flvURL, flvFileName)
      isStartSteam.value = true
      nextTick(() => {
        if (attempt === generation) initFlv(streamKey)
      })
      return
    }
    if (res.code === 513003 || res.code === 13003) {
      flvURL.value = getImageUrl(config.flvURL, device_sn.value + '-' + cameraSelected.value + '.flv')
      isStartSteam.value = true
      nextTick(() => {
        if (attempt === generation) initFlv(streamKey)
      })
      return
    }
    isStartSteam.value = false
    isPlay.value = false
    activeStreamKey = ''
    liveError.value = res.message || '无人机直播未开启，请确认无人机在线后重试'
  } catch {
    if (attempt !== generation) return
    isStartSteam.value = false
    isPlay.value = false
    activeStreamKey = ''
    liveError.value = '无人机直播开启失败，请确认无人机在线后重试'
  } finally {
    if (attempt === generation) {
      startingStreamKey = ''
      liveLoading.value = false
    }
  }
}

function destroyFlv () {
  window.clearTimeout(firstFrameTimer)
  if (retryTimer) {
    window.clearTimeout(retryTimer)
    retryTimer = undefined
  }
  if (!flvPlayer.value) return
  flvPlayer.value.pause()
  flvPlayer.value.unload()
  flvPlayer.value.detachMediaElement()
  flvPlayer.value.destroy()
  flvPlayer.value = null
}

/* 请求后端停止推流
*
*/
const onStop = () => {
  videoId.value =
    droneSelected.value + '/' + cameraSelected.value + '/' + (videoSelected.value || nonSwitchable + '-0')

  stopLivestream({
    video_id: videoId.value
  }).then(res => {
    if (res.code === 0) {
      // message.success(res.message)
      liveState.value = false
      lensSelected.value = undefined
      // console.log('stop play livestream')
    }
  })
}
/**
 * 初始化
 */
function initFlv (streamKey = getStreamKey()) {
  if (!videoRef.value || !flvURL.value) {
    liveError.value = '无人机直播地址或播放器不可用'
    return
  }
  if (videoRef.value) {
    if (canPlayDroneLive(flvjs)) {
      try {
        destroyFlv()
        flvPlayer.value = createDroneLivePlayer(flvjs, {
          type: 'flv',
          // url: 'http://127.0.0.1:80/live?port=1935&app=live&stream=test',
          // url: 'http://172.20.63.56:8180/live/12345.flv',
          url: flvURL.value,
          isLive: true,
          hasAudio: false,
          hasVideo: true
        }, {
          enableWorker: false,
          enableStashBuffer: false,
          lazyLoad: false,
          lazyLoadMaxDuration: 0,
          lazyLoadRecoverDuration: 0,
          deferLoadAfterSourceOpen: false,
          fixAudioTimestampGap: true,
          autoCleanupSourceBuffer: true,
          // fit: 'fill'
        })
        const player = flvPlayer.value
        const onFailure = () => {
          if (flvPlayer.value !== player) return
          destroyFlv()
          isPlay.value = false
          activeStreamKey = ''
          if (++playbackRetries <= 2) {
            retryTimer = window.setTimeout(() => initFlv(streamKey), 1500)
          } else {
            liveError.value = '未收到无人机视频，请重试'
          }
        }
        player.on(flvjs.Events.ERROR, onFailure)
        firstFrameTimer = window.setTimeout(onFailure, 20000)
        if (flvPlayer.value) {
          flvPlayer.value.attachMediaElement(videoRef.value)
          flvPlayer.value.load()
        }
        activeStreamKey = streamKey
      } catch (error) {
        console.log('创建播放器实例时发生错误:', error)
        isPlay.value = false
        activeStreamKey = ''
        liveError.value = '无法创建无人机播放器，请重试'
      }
    } else {
      isPlay.value = false
      activeStreamKey = ''
      liveError.value = '当前浏览器不支持无人机直播播放'
      console.log('由于视频文件损坏或是该视频使用了你的浏览器不支持的功能')
    }
  }
}

function onPlaying () {
  if (!flvPlayer.value) return
  window.clearTimeout(firstFrameTimer)
  isPlay.value = true
}

/**
 * 播放
 */
function onStart () {
  flvPlayer.value.play()
}
/**
 * 暂停
 */
const onPause = () => flvPlayer.value.pause()
/**
 * 销毁
 */
const destory = () => {
  if (retryTimer) window.clearTimeout(retryTimer)
  destroyFlv()
  startingStreamKey = ''
  activeStreamKey = ''
}
onUnmounted(() => {
  generation++
  // onStop()
  // 后端直播需要常驻给上级平台拉流，离开页面不调用 onStop，只销毁前端播放器。
  destory()
})

const onSwitch = () => {
  if (lensSelected.value === undefined || lensSelected.value === nonSwitchable) {
    message.info('The ' + nonSwitchable + ' lens cannot be switched, please select the lens to be switched.', 8)
    return
  }
  changeLivestreamLens({
    video_id: videoId.value,
    video_type: lensSelected.value
  }).then(res => {
    if (res.code === 0) {
      // message.success('Switching live camera successfully.')
    }
  })
}

async function switchLiveLens (lens: string, payloadIndex: string) {
  const id = videoId.value
  if (!isStartSteam.value || liveLoading.value || !id || liveError.value) throw new Error('无人机直播尚未就绪')
  if (id.split('/')[0] !== props.sn || !payloadIndex) throw new Error('当前直播与所选负载相机不一致')
  const res = await changeLivestreamLens({ video_id: id, video_type: lens })
  if (res.code !== 0) throw new Error(res.message || `直播镜头切换失败，错误码：${res.code}`)
  if (videoId.value === id) lensSelected.value = lens
}
defineExpose({ switchLiveLens })

</script>

<style lang="scss" scoped>
@import '/@/styles/index.scss';

// 下拉框
.select-operation {
  :deep(.el-select__placeholder) {
    font-size: 14px;
    font-weight: 500;
    color: #A8ABB2;
  }

  :deep(.el-select__wrapper) {

    // background: rgba(59, 116, 255, 0.15);
    background-color: #0B2756;
    // box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
    // border: 1px solid #719fff;
    // border-radius: 4px;
    width: 100px;
    height: 30px;
  }

  /**修改下拉图标颜色 */
  :deep(.el-select__caret) {
    color: #ffffff;
  }

  :deep(.el-select-dropdown) {
    background: #012b78;
    box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
    border: 1px solid #719fff;
  }

  :deep(.el-select-dropdown__item) {
    font-size: 14px;
    font-weight: 500;
    color: #ffffff;
  }

  :deep(.el-select-dropdown__item.is-hovering) {

    background-color: skyblue;
  }
}
</style>

<style scoped>
.live-error {
  position: absolute;
  inset: 0;
  background: #111;
  color: #fff;
  display: grid;
  place-content: center;
  gap: 8px;
}
</style>
