import {defineConfig,devices} from '@playwright/test';
export default defineConfig({testDir:'./e2e',testMatch:'real-backend.spec.ts',workers:1,timeout:180000,reporter:'./e2e/safe-reporter.ts',
  use:{baseURL:'http://127.0.0.1:5173',actionTimeout:15000,trace:'off',screenshot:'off',video:'off'},
  projects:[{name:'chromium',use:{...devices['Desktop Chrome']}}],
  webServer:{command:'npm run dev',url:'http://127.0.0.1:5173',reuseExistingServer:false,timeout:30000,
    env:{VITE_API_BASE_URL:process.env.E2E_BACKEND_URL||'http://127.0.0.1:8081'}}});
