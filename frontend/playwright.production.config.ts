import {defineConfig,devices} from '@playwright/test';
export default defineConfig({testDir:'./e2e',testMatch:['production.spec.ts','unified-studio.spec.ts','premium-collection.spec.ts','wedding-microsite.spec.ts','personalization.spec.ts','billing-payments.spec.ts','security-headers.spec.ts','ingress.spec.ts'],outputDir:'test-results-production',reporter:'./e2e/safe-reporter.ts',
  // The existing Studio scenarios share fixture credentials and a draft list.
  workers:1,
  use:{...devices['Desktop Chrome'],baseURL:process.env.E2E_BACKEND_URL||'http://127.0.0.1:8081',actionTimeout:15000,trace:'off',screenshot:'off',video:'off'}});
