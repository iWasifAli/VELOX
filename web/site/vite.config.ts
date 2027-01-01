import { copyFileSync, mkdirSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { connections, publishableKey } from '../connect-policy'
import { emblemAssets } from './emblem-assets'
import { pages } from './src/routes'
import { defineConfig, loadEnv } from 'vite'
import react from '@vitejs/plugin-react'
import tailwind from '@tailwindcss/vite'

export default defineConfig(({ mode }) => {
  const preview = mode === 'pages'
  const env: Record<string, string> = preview ? {} : loadEnv(mode, '.')
  publishableKey(env.VITE_SUPABASE_PUBLISHABLE_KEY)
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
    define: { __BADGES__: JSON.stringify(emblemAssets(mode, env.VITE_BADGE_MAKES)) },
    build: { license: { fileName: 'licenses.txt' }, target: 'es2020', outDir: preview ? 'dist-pages/VELOX' : 'dist' },
  }
})
