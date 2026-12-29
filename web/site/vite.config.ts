import { copyFileSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { connections } from '../connect-policy'
import { pages } from './src/routes'
import { defineConfig, loadEnv } from 'vite'
import react from '@vitejs/plugin-react'
import tailwind from '@tailwindcss/vite'
import logos from 'car-brand-logos/brands.json' with { type: 'json' }
import vehicles from '../../assets/vehicles/pakistan.json'

export default defineConfig(({ mode }) => {
  // Brand marks are for internal identification until cleared individually for release.
  const preview = mode === 'pages'
  const env: Record<string, string> = preview ? {} : loadEnv(mode, '.')
  const permissions = preview ? [] : env.VITE_BADGE_MAKES?.split(',')
    .map((name) => name.trim())
  const badges: Record<string, string> = {}
  for (const make of new Set(vehicles.map((car) => car.make))) {
    if (!(permissions?.includes(make) ?? mode === 'development')) continue
    const filename = Object.entries(logos).find(
      ([name]) => name.toLowerCase() === make.toLowerCase(),
    )?.[1]
    if (!filename || !/^[a-z0-9-]+\.(png|svg)$/.test(filename)) continue
    const data = readFileSync('node_modules/car-brand-logos/' + filename, 'base64')
    badges[make] = 'data:image/' + (filename.endsWith('.png') ? 'png' : 'svg+xml') + ';base64,' + data
  }
  return {
    ...(preview && { base: '/VELOX/', envDir: false, envPrefix: [] }),
    plugins: [
      react(),
      tailwind(),
      connections(env.VITE_API_ORIGIN, env.VITE_SUPABASE_URL),
      preview && {
        name: 'velox-pages',
        writeBundle({ dir }) {
          if (!dir) throw new Error('A Pages output directory is required')
          for (const path of Object.keys(pages)) {
            if (path === '/') continue
            const folder = join(dir, path)
            mkdirSync(folder, { recursive: true })
            copyFileSync(join(dir, 'index.html'), join(folder, 'index.html'))
          }
          writeFileSync(join(dir, '.nojekyll'), '')
        },
      },
    ],
    cacheDir: mode === 'test' ? '.vite/test' : '.vite/site',
    optimizeDeps: {
      include: [
        'three',
        'three/addons/loaders/GLTFLoader.js',
        'three/addons/controls/OrbitControls.js',
      ],
    },
    server: { fs: { allow: ['.', '../../assets/vehicles'] } },
    define: { __BADGES__: JSON.stringify(badges) },
    build: { license: { fileName: 'licenses.txt' }, target: 'es2020', outDir: preview ? 'dist-pages/VELOX' : 'dist' },
  }
})
