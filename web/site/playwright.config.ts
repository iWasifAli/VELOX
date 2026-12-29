import { existsSync } from 'node:fs'
import { defineConfig } from '@playwright/test'
import { baseURL, fixture } from './tests/environment'

const executablePath =
  process.env.CHROMIUM_PATH || (existsSync('/usr/bin/chromium') ? '/usr/bin/chromium' : undefined)

export default defineConfig({
  testDir: './tests',
  testMatch: '**/*.e2e.ts',
  timeout: 60000,
  use: {
    baseURL,
    browserName: 'chromium',
    launchOptions: { executablePath },
    serviceWorkers: 'block',
    reducedMotion: 'reduce',
  },
  webServer: {
    command: 'npm run dev -- --mode test --host 127.0.0.1 --port 5183 --strictPort',
    url: baseURL,
    env: fixture,
    reuseExistingServer: false,
  },
})
