function createWhepUrl (flvUrl) {
  const videoUrl = new URL(flvUrl, window.location.href)
  const match = /^\/live\/([^/]+)\.flv$/i.exec(videoUrl.pathname)
  if (!match) return null
  const url = new URL(window.CURRENT_CONFIG.rtcURL, window.location.href)
  const candidate = /:(\d+)$/.exec(url.searchParams.get('eip') || '')
  url.protocol = videoUrl.protocol
  url.hostname = videoUrl.hostname
  url.pathname = '/rtc/v1/whep/'
  url.search = `?app=live&stream=${encodeURIComponent(decodeURIComponent(match[1]))}&eip=${videoUrl.hostname}:${candidate ? candidate[1] : '8000'}`
  url.hash = ''
  return url
}

export function canPlayDroneLive (flv) {
  return typeof RTCPeerConnection === 'function' || flv.isSupported()
}

export function createDroneLivePlayer (flv, source, options) {
  let video, rtc, legacy
  const onError = new Set()
  function closeRtc () {
    if (!rtc) return
    const session = rtc; rtc = null; clearTimeout(session.timer); session.abort.abort()
    session.pc.ontrack = session.pc.onconnectionstatechange = null; session.pc.close()
    video.removeEventListener('playing', session.onPlaying); video.removeEventListener('error', session.fallback)
    if (session.stream && video.srcObject === session.stream) video.srcObject = null
  }
  function closeLegacy () { if (legacy) { const player = legacy; legacy = null; player.destroy() } }
  function startFlv () {
    try {
      legacy = flv.createPlayer(source, options)
      legacy.on(flv.Events.ERROR, (...error) => onError.forEach(handler => handler(...error)))
      legacy.attachMediaElement(video); legacy.load(); if (legacy && video && video.autoplay) legacy.play().catch(() => {})
    } catch (error) { closeLegacy(); onError.forEach(handler => handler('MediaError', 'DRONE_PLAYBACK_ERROR', { msg: error.message })) }
  }
  function load () {
    if (!video || rtc || legacy) return
    let url, pc
    try { if (typeof RTCPeerConnection !== 'function' || !(url = createWhepUrl(source.url))) return startFlv(); pc = new RTCPeerConnection({ bundlePolicy: 'max-bundle' }) } catch { return startFlv() }
    const session = rtc = { pc, abort: new AbortController(), stream: null, playing: false }
    const fallback = session.fallback = () => { if (rtc !== session) return; closeRtc(); startFlv() }
    session.onPlaying = () => { if (rtc !== session || !session.stream || video.srcObject !== session.stream) return; session.playing = true; clearTimeout(session.timer) }
    session.timer = setTimeout(fallback, 10000)
    pc.onconnectionstatechange = () => { if (rtc !== session) return; if (pc.connectionState === 'failed') fallback(); else if (pc.connectionState === 'disconnected' && session.playing) { clearTimeout(session.timer); session.timer = setTimeout(fallback, 7000) } else if (pc.connectionState === 'connected' && session.playing) clearTimeout(session.timer) }
    pc.ontrack = ({ track, streams }) => { if (rtc !== session) return; session.stream = streams[0] || new MediaStream([track]); video.srcObject = session.stream; if (video.autoplay) video.play().catch(() => {}) }
    video.addEventListener('playing', session.onPlaying); video.addEventListener('error', fallback)
    ;(async () => { try { pc.addTransceiver('video', { direction: 'recvonly' }); await pc.setLocalDescription(await pc.createOffer()); if (rtc !== session) return; const response = await fetch(url, { method: 'POST', headers: { 'Content-Type': 'application/sdp' }, body: pc.localDescription.sdp, signal: session.abort.signal }); if (!response.ok) throw new Error(`WHEP HTTP ${response.status}`); const sdp = await response.text(); if (rtc === session) await pc.setRemoteDescription({ type: 'answer', sdp }) } catch { fallback() } })()
  }
  function unload () { closeRtc(); closeLegacy() }
  function detachMediaElement () { unload(); video = null }
  return { on (event, handler) { if (event === flv.Events.ERROR) onError.add(handler) }, attachMediaElement (element) { detachMediaElement(); video = element; video.muted = true; video.playsInline = true }, load, play () { return video ? video.play() : Promise.resolve() }, pause () { if (video) video.pause() }, unload, detachMediaElement, destroy () { detachMediaElement(); onError.clear() } }
}
