import { defineConfig } from '@playwright/test'
import config from './playwright.config'

const baseURL = 'http://127.0.0.1:5192/VELOX/'

export default defineConfig({
  ...config,
  testMatch: '**/*.pages.ts',
  workers: 1,
  use: {
    ...config.use,
    baseURL,
    launchOptions: {
      ...config.use?.launchOptions,
      args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader'],
    },
  },
  webServer: {
    // Test a real static host. A Vite SPA fallback could hide missing route directories.
    command: 'python3 -m http.server 5192 --bind 127.0.0.1 --directory dist-pages',
    url: baseURL,
    reuseExistingServer: false,
  },
})
