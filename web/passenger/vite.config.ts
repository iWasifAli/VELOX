import { defineConfig, loadEnv } from 'vite'
import react from '@vitejs/plugin-react'
import { connections } from '../connect-policy'

export default defineConfig(({ mode }) => ({
  base: '/passenger/',
  plugins: [react(), connections(loadEnv(mode, '.').VITE_API_ORIGIN)],
  build: { target: 'es2020', license: { fileName: 'licenses.txt' } },
}))
