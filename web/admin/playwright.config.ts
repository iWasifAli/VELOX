import { existsSync } from 'node:fs'
import { defineConfig } from '@playwright/test'

const baseURL = 'http://127.0.0.1:5193/admin/'
const executablePath =
  process.env.CHROMIUM_PATH || (existsSync('/usr/bin/chromium') ? '/usr/bin/chromium' : undefined)

export default defineConfig({
  testDir: './tests',
  testMatch: '**/*.e2e.ts',
  workers: 1,
  timeout: 45000,
  expect: { timeout: 10000 },
  use: {
    baseURL,
    browserName: 'chromium',
    launchOptions: { executablePath },
    serviceWorkers: 'block',
    reducedMotion: 'reduce',
  },
  webServer: {
    command: 'npm run demo -- --port 5193 --strictPort',
    url: baseURL,
    reuseExistingServer: false,
    timeout: 90000,
  },
})
