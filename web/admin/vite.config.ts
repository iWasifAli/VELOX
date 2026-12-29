import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import { demoApi } from './demo/server'

export default defineConfig(({ command, mode }) => ({
  base: '/admin/',
  plugins: [
    react(),
    command === 'serve' &&
      mode === 'demo' && {
        name: 'loopback-admin-demo',
        configureServer(server) {
          server.middlewares.use(demoApi())
        },
      },
  ],
  server: { host: '127.0.0.1' },
  build: {
    license: { fileName: 'licenses.txt' },
    target: 'es2022',
    rollupOptions: {
      output: { manualChunks: { motion: ['motion/react'], tables: ['@tanstack/react-table'] } },
    },
  },
}))
