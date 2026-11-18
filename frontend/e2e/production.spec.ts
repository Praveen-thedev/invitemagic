import {test,expect} from '@playwright/test';
test('Spring Boot serves the built SPA and preserves API authorization',async({page,request})=>{
  await page.goto('/');await expect(page.getByRole('heading',{name:/An invitation/})).toBeVisible();
  await page.goto('/templates/ROYAL_GOLD');await expect(page.getByRole('heading',{name:/Royal Gold/})).toBeVisible();
  await page.goto('/dashboard');await expect(page.getByRole('heading',{name:'Welcome back'})).toBeVisible();
  expect((await request.get('/api/v1/invitations')).status()).toBe(401);
  expect((await request.get('/app.js')).status()).toBe(200);
  expect((await request.get('/app.css')).status()).toBe(200);
  await page.goto('/#catalog');await expect(page).toHaveURL(/\/templates$/);
  await page.getByLabel('App language',{exact:true}).selectOption('hi');
  await page.reload();
  await expect(page.locator('html')).toHaveAttribute('lang','hi');
  await expect(page.getByRole('heading',{name:'एक यादगार पहली झलक'})).toBeVisible();

});
