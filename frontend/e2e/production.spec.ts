import {test,expect} from '@playwright/test';
test('Spring Boot serves the built SPA and preserves API authorization',async({page,request})=>{
  await page.goto('/');await expect(page.getByRole('heading',{name:/An invitation/})).toBeVisible();
  await page.goto('/templates/ROYAL_GOLD');await expect(page.getByRole('heading',{name:/Royal Gold/})).toBeVisible();
  await page.goto('/dashboard');await expect(page.getByRole('heading',{name:'Welcome back'})).toBeVisible();
  expect((await request.get('/api/v1/invitations')).status()).toBe(401);
  expect((await request.get('/api/v1/cinematic/templates')).status()).toBe(401);
  expect((await request.get('/api/v1/invitations/1/ceremonies')).status()).toBe(401);
  expect((await request.get('/api/v1/invitations/1/cinematic/videos')).status()).toBe(401);
  const deepLink=await page.goto('/invitations/1/cinematic');
  expect(deepLink?.status()).toBe(200);
  await expect(page).toHaveURL(/\/login$/);
  expect((await request.get('/app.js')).status()).toBe(200);
  expect((await request.get('/app.css')).status()).toBe(200);
  await page.goto('/#catalog');await expect(page).toHaveURL(/\/templates$/);
  await page.getByLabel('App language',{exact:true}).selectOption('hi');
  await page.reload();
  await expect(page.locator('html')).toHaveAttribute('lang','hi');
  await expect(page.getByRole('heading',{name:'एक यादगार पहली झलक'})).toBeVisible();

});

test('Spring Boot serves ceremony and cinematic previews from the packaged bundle',async({page})=>{
  const {E2E_SHARED_FIRST,CEREMONY_TEST_LOGIN,CEREMONY_TEST_PASSWORD}=process.env;
  test.skip(!E2E_SHARED_FIRST || !CEREMONY_TEST_LOGIN || !CEREMONY_TEST_PASSWORD,
    'Requires an owned invitation in the disposable backend fixture');
  await page.goto(`/invitations/${E2E_SHARED_FIRST}`);
  await page.getByLabel('Email address').fill(CEREMONY_TEST_LOGIN!);
  await page.getByLabel('Password',{exact:true}).fill(CEREMONY_TEST_PASSWORD!);
  await page.getByRole('button',{name:'Sign in',exact:true}).click();
  const schedule=page.getByRole('region',{name:'Ceremony schedule'});
  await expect(schedule.getByRole('article',{name:'हल्दी 💌'})).toBeVisible();
  await schedule.getByRole('button',{name:'Add ceremony',exact:true}).click();
  await expect(schedule.getByLabel('Ceremony title')).toBeEditable();
  const cinematic=page.getByRole('region',{name:'Cinematic preview'});
  await expect(cinematic).toHaveCount(0);
  await page.getByRole('link',{name:'Cinematic Studio'}).click();
  await expect(page.getByRole('link',{name:'Cinematic Studio'})).toHaveAttribute('aria-current','page');
  await cinematic.getByLabel('Scene language').selectOption('hi');
  await cinematic.getByRole('button',{name:'Generate storyboard'}).click();
  const frame=cinematic.getByRole('img',{name:'Scene preview for सादर आमंत्रण'});
  await expect(frame).toBeVisible({timeout:15000});
  await expect.poll(()=>frame.evaluate((img:HTMLImageElement)=>img.naturalWidth)).toBe(576);
  if(process.env.E2E_VIDEO==='true') {
    const jobs=page.getByRole('list',{name:'Video jobs'});
    await expect(jobs.getByText('Completed',{exact:true})).toBeVisible();
    await jobs.getByRole('button',{name:'Load video for playback'}).click();
    await expect.poll(()=>page.locator('video.video-playback').evaluate((element:HTMLVideoElement)=>element.videoWidth))
      .toBe(1080);
  }
});
