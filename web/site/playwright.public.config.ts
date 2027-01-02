import { defineConfig } from '@playwright/test'
import config from './playwright.config'

export default defineConfig({
  testDir: './tests',
  testMatch: '**/*.public.ts',
  timeout: 240_000,
  use: { ...config.use, viewport: { width: 390, height: 844 } },
})
