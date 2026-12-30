import vue from '@vitejs/plugin-vue'
// config alias
import fs from 'fs'
import path from 'path'
import { ConfigEnv, defineConfig, loadEnv, UserConfigExport } from 'vite'
import ViteComponents, { AntDesignVueResolver } from 'vite-plugin-components'
// Introduce eslint plugin
import eslintPlugin from 'vite-plugin-eslint'
import OptimizationPersist from 'vite-plugin-optimize-persist'
import PkgConfig from 'vite-plugin-package-config'
import viteSvgIcons from 'vite-plugin-svg-icons'
// import { viteVConsole } from "vite-plugin-vconsole";
import cesium from 'vite-plugin-cesium'

// https://vitejs.dev/config/
export default ({ command, mode }: ConfigEnv): UserConfigExport => {
  const localPreview = command === 'serve' && mode === 'production'
  const localProduction = localPreview || (command === 'serve' && mode === 'production')
  const env = loadEnv(mode, path.resolve(__dirname, 'env'), 'DEV_MAP_')
  const mapTarget = (!localPreview && env.DEV_MAP_TILE_TARGET) || ''
  const tileTarget = mapTarget.trim().replace(/\/+$/, '')
  if (tileTarget && !/^https?:\/\//i.test(tileTarget)) {
    throw new Error('DEV_MAP_TILE_TARGET 必须是 http:// 或 https:// 开头的地图服务地址')
  }
  const mapProxy = {
    '^/api/(?:map1/)?[0-9]+/[0-9]+/[0-9]+\\.png(?:\\?.*)?$': {
      target: tileTarget || 'http://192.168.160.1:19922',
      changeOrigin: true,
      proxyTimeout: 10000,
      ...(localPreview ? { cache: false } : {}),
      rewrite: (path: string) => path.replace(/^\/api/, '')
    }
  }
  const config = defineConfig({
    plugins: [
      {
        name: 'local-tile-cache-dev-api',
        configureServer (server) {
          if (tileTarget) return
          const tileRoot = path.resolve(__dirname, 'map_xyz_9')
          server.middlewares.use((req, res, next) => {
            const match = /^\/api\/(\d{1,2})\/(\d+)\/(\d+)\.png$/.exec(req.url || '')
            if (!match) {
              next()
              return
            }
            const file = path.join(tileRoot, match[1], match[2], `${match[3]}.png`)
            if (!fs.existsSync(file)) {
              next()
              return
            }
            res.statusCode = 200
            res.setHeader('Content-Type', 'image/png')
            res.setHeader('Cache-Control', 'public, max-age=86400')
            fs.createReadStream(file).pipe(res)
          })
        }
      },
      {
        name: 'local-built-html',
        configureServer (server) {
          if (mode !== 'production') return
          const htmlFile = path.resolve(__dirname, 'dist', 'index.html')
          if (!fs.existsSync(htmlFile)) return
          const html = fs.readFileSync(htmlFile, 'utf8')
          server.middlewares.use((req, res, next) => {
            const pathname = (req.url || '').split('?')[0]
            const assetPath = pathname.startsWith('/@/') ? pathname.slice(2) : pathname
            const assetRoot = path.resolve(__dirname, 'dist')
            const asset = path.resolve(assetRoot, assetPath.slice(1))
            if (req.method === 'GET' && ['/assets/', '/amap/', '/cesium/', '/model/', '/terrain/', '/geoid/'].some(dir => assetPath.startsWith(dir)) && asset.startsWith(assetRoot + path.sep)) {
              if (!fs.existsSync(asset) || !fs.statSync(asset).isFile()) {
                res.statusCode = 404
                res.end()
                return
              }
              res.statusCode = 200
              res.setHeader('Content-Type', asset.endsWith('.js') ? 'application/javascript; charset=utf-8' : asset.endsWith('.css') ? 'text/css; charset=utf-8' : asset.endsWith('.png') ? 'image/png' : asset.endsWith('.svg') ? 'image/svg+xml' : asset.endsWith('.woff2') ? 'font/woff2' : asset.endsWith('.woff') ? 'font/woff' : asset.endsWith('.ttf') ? 'font/ttf' : 'application/octet-stream')
              res.setHeader('Cache-Control', 'public, max-age=31536000, immutable')
              const stream = fs.createReadStream(asset)
              stream.on('error', () => { if (!res.headersSent) res.statusCode = 404; res.end() })
              stream.pipe(res)
              return
            }
            if (req.method === 'GET' && (pathname === '/' || pathname === '/index.html' ||
              (!pathname.startsWith('/assets/') && !pathname.startsWith('/@') && !pathname.includes('.')))) {
              res.statusCode = 200
              res.setHeader('Content-Type', 'text/html; charset=utf-8')
              res.end(html)
              return
            }
            next()
          })
        }
      },
      {
        name: 'solar-3d-preview-dev-api',
        configureServer (server) {
          let latestPreview = null
          let latestPreviewVersion = 0

          server.middlewares.use('/dev-api/solar3d-edited', (req, res, next) => {
            if (req.method === 'OPTIONS') {
              res.statusCode = 204
              res.end()
              return
            }

            if (req.method !== 'POST') {
              next()
              return
            }

            let body = ''
            req.on('data', chunk => {
              body += chunk
            })
            req.on('end', async () => {
              const requestId = req.headers['x-solar-edited-request-id'] || `solar-edited-${Date.now()}`
              const startedAt = Date.now()
              req.on('close', () => {
                console.warn(`[SolarEdited][${requestId}] client closed, elapsed=${Date.now() - startedAt}ms`)
              })
              console.log(`[SolarEdited][${requestId}] forward start, bytes=${body.length}`)
              const controller = new AbortController()
              const timer = setTimeout(() => controller.abort(), 120000)

              try {
                const upstream = await fetch('http://172.20.63.157:5001/solar/edited', {
                  method: 'POST',
                  headers: { 'Content-Type': 'application/json', 'Connection': 'close' },
                  body,
                  signal: controller.signal
                })
                const text = await upstream.text()
                console.log(`[SolarEdited][${requestId}] forward done, status=${upstream.status}, bytes=${text.length}`)
                res.statusCode = upstream.status
                res.setHeader('Content-Type', upstream.headers.get('content-type') || 'application/json; charset=utf-8')
                res.setHeader('Connection', 'close')
                res.end(text, () => {
                  console.log(`[SolarEdited][${requestId}] response sent, elapsed=${Date.now() - startedAt}ms`)
                })
              } catch (error) {
                console.error(`[SolarEdited][${requestId}] forward failed:`, error)
                res.statusCode = 504
                res.setHeader('Content-Type', 'application/json; charset=utf-8')
                res.setHeader('Connection', 'close')
                res.end(JSON.stringify({
                  code: 504,
                  message: error?.name === 'AbortError' ? '航线服务回传超时' : '航线服务回传失败',
                  detail: error?.message || String(error)
                }))
              } finally {
                clearTimeout(timer)
              }
            })
          })

          server.middlewares.use('/dev-api/solar3d-preview', (req, res, next) => {
            if (req.method === 'OPTIONS') {
              res.statusCode = 204
              res.end()
              return
            }

            if (req.method === 'GET') {
              res.setHeader('Cache-Control', 'no-store, no-cache, must-revalidate, proxy-revalidate')
              res.setHeader('Pragma', 'no-cache')
              res.setHeader('Expires', '0')
              res.setHeader('Content-Type', 'application/json; charset=utf-8')
              res.end(JSON.stringify({ code: 0, data: latestPreview, version: latestPreviewVersion }))
              return
            }

            if (req.method === 'POST') {
              let body = ''
              req.on('data', chunk => { body += chunk })
              req.on('end', () => {
                try {
                  latestPreview = JSON.parse(body || '{}')
                  latestPreviewVersion = Date.now()
                  server.ws.send('solar3d-preview-updated', {
                    payload: latestPreview,
                    version: latestPreviewVersion
                  })
                  res.setHeader('Content-Type', 'application/json; charset=utf-8')
                  res.end(JSON.stringify({ code: 0, message: 'preview received' }))
                } catch (error) {
                  res.statusCode = 400
                  res.setHeader('Content-Type', 'application/json; charset=utf-8')
                  res.end(JSON.stringify({ code: 400, message: 'invalid json' }))
                }
              })
              return
            }

            next()
          })
        }
      },
      vue(),
      {
        ...cesium(),
        // Copy/serve Cesium as before, but load it only through cesium-loader.
        // An eager HTML script crashes Firefox 79 before the 2D app can start.
        transformIndexHtml () { return [] }
      },
      eslintPlugin({
        fix: true,
      }),
      ViteComponents({
        customComponentResolvers: [AntDesignVueResolver()],
      }),
      viteSvgIcons({
        // 指定需要缓存的图标文件夹
        iconDirs: [path.resolve(process.cwd(), 'src/assets/icons')],
        // 指定symbolId格式
        symbolId: 'icon-[dir]-[name]',
      }),
      // viteVConsole({
      //   entry: path.resolve(__dirname, "./src/main.ts"), // 入口文件
      //   localEnabled: command === "serve", // serve开发环境下
      //   // enabled: command !== 'serve' || mode === 'test', // 打包环境下/发布测试包,
      //   config: {
      //     // vconsole 配置项
      //     maxLogNumber: 1000,
      //     theme: "light",
      //   },
      // }),
      PkgConfig(),
      OptimizationPersist(),
      // [svgBuilder('./src/assets/icons/')] // All svg under src/icons/svg/ have been imported here, no need to import separately
    ],
    server: {
      port: 8089,
      host: '0.0.0.0',
      ...(localPreview ? { strictPort: true, proxy: mapProxy } : {}),
      proxy: {
        ...(localPreview ? {} : mapProxy),
        // 代理配置
        // '/api': {
        //   target: 'http://127.0.0.1:18082',
        //   changeOrigin: true,
        //   rewrite: (path) => path.replace(/^\/api/, ''),
        // },
        '/pathplanning': {
          target: 'http://172.20.63.238:9527',
          changeOrigin: true,
          rewrite: (path) => path.replace(/^\/path/, ''),
        },
        '/solar-route': {
          target: 'http://172.20.63.157:5001',
          changeOrigin: true,
          rewrite: (path) => path.replace(/^\/solar-route/, ''),
        },
        '/pathtest1': {
          target: 'https://shona-unsyntactical-quotidianly.ngrok-free.dev',
          changeOrigin: true,
          secure: false,
          rewrite: (path) => {
            const newPath = path.replace(/^\/pathtest1/, '')
            console.log('[Proxy] 原始路径:', path, '-> 代理路径:', newPath)
            return newPath
          },
          configure: (proxy) => {
            let reported = false
            proxy.on('proxyReq', () => { reported = false })
            proxy.on('error', (err, _req, res) => {
              if ('writeHead' in res && !res.headersSent) {
                res.statusCode = 502
                res.end('路径规划代理暂时不可用，请检查服务 172.20.63.238:9527')
              }
              if (!reported) {
                reported = true
                console.error('[路径规划代理] 连接失败:', err.code || err.message)
              }
            })
          },
        },
        // '/mapi': {
        //   target: 'http://172.20.63.157:9000',
        //   changeOrigin: true,
        //   rewrite: (path) => path.replace(/^\/mapi/, ''),
        // },
        '/api': {
          target: 'http://192.168.160.1:19922', // 后端接口地址
          changeOrigin: true, // 是否更改请求头中的 Origin
          rewrite: (path) => path.replace(/^\/api/, '') // 去除 /api 前缀
        }
      },
    },
    envDir: './env',
    resolve: {
      alias: [
        {
          // https://github.com/vitejs/vite/issues/279#issuecomment-635646269
          find: '/@',
          replacement: path.resolve(__dirname, './src'),
        },
      ],
    },
    css: {
      preprocessorOptions: {
        scss: {
          // example : additionalData: `@import "./src/design/styles/variables";`
          // dont need include file extend .scss
          silenceDeprecations: ['legacy-js-api'],
          additionalData: `
          @use "./src/styles/variables" as *;
          @use "./src/styles/common" as *;
        `,
        },
      },
    },
    base: '/',
    build: {
      target: ['es2020'], // 最低支持 es2015
      sourcemap: false,
      rollupOptions: {
        output: {
          manualChunks: {
            agora: ['agora-rtc-sdk-ng'],
            flv: ['flv.js'],
            pixelstreaming: [
              '@epicgames-ps/lib-pixelstreamingfrontend-ue5.4',
              '@epicgames-ps/lib-pixelstreamingfrontend-ui-ue5.4'
            ],
            antd: ['ant-design-vue'],
            'element-plus': ['element-plus'],
          }
        }
      }
    },
  })
  return config
}
