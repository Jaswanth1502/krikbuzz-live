import { defineConfig } from '@playwright/test'

// End-to-end tests against a running stack (Vite dev server -> Spring Boot -> PostgreSQL, ML service).
// Start the stack first (see SETUP_GUIDE.md). E2E_ADMIN_LOGIN / E2E_ADMIN_PASSWORD must name an ADMIN user.
export default defineConfig({
  testDir: './e2e',
  timeout: 90_000,
  workers: 1,
  reporter: [['list']],
  use: {
    baseURL: process.env.E2E_BASE_URL || 'http://localhost:5173',
    launchOptions: process.env.E2E_CHROME_PATH ? { executablePath: process.env.E2E_CHROME_PATH } : {},
    screenshot: 'only-on-failure',
    trace: 'retain-on-failure',
  },
  outputDir: 'e2e/.results',
})
