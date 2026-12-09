import {test,expect,type Page} from '@playwright/test';

const login=process.env.CEREMONY_TEST_LOGIN;
const password=process.env.CEREMONY_TEST_PASSWORD;
test.skip(process.env.E2E_PREMIUM!=='true'||!login||!password,'Requires a disposable catalog with premium reference data');

async function signIn(page:Page,hindi=false) {
  await page.getByLabel(hindi?'ईमेल पता':'Email address').fill(login!);
  await page.getByLabel(hindi?'पासवर्ड':'Password',{exact:true}).fill(password!);
  await page.getByRole('button',{name:hindi?'साइन इन करें':'Sign in',exact:true}).click();
}

test('discoverable bilingual collection, lazy samples and keyboard catalog filters',async({page,request},info)=>{
  await page.setViewportSize({width:1280,height:900});
  const started=Date.now();
  const first=await request.get('/api/v1/templates');
  const cold=Date.now()-started;
  const secondStart=Date.now();
  const second=await request.get('/api/v1/templates');
  console.log('PREMIUM_CATALOG cold_ms=%d warm_ms=%d',cold,Date.now()-secondStart);
  expect(first.ok()&&second.ok()).toBeTruthy();
  const catalog=await first.json() as Array<{templateCode:string;family?:{cinematicCode:string}}>;
  expect(catalog.filter(card=>card.family)).toHaveLength(5);
  expect(catalog.some(card=>card.templateCode==='ROYAL_GOLD')).toBeTruthy();
  if(process.env.E2E_COMPLETE_CATALOG==='true'){
    expect(catalog.map(card=>card.templateCode).sort()).toEqual([
      'BLACK_GOLD_CARD','BOTANICAL','DIVINE_HERITAGE_CARD','FLORAL_ROMANCE_CARD',
      'MODERN_ELEGANCE_CARD','ROYAL_GOLD','ROYAL_MAROON','ROYAL_PALACE_CARD',
    ]);
  }
  const variant='/api/v1/templates/FLORAL_ROMANCE_CARD/preview?size=thumbnail';
  const thumbnail=await request.get(variant+'&language=hi');
  expect(thumbnail.status()).toBe(200);
  expect(thumbnail.headers()['content-type']).toContain('image/png');
  expect((await thumbnail.body()).length).toBeLessThan(128*1024);
  await page.goto('/templates');
  const entries=page.locator('.template-card');
  await expect(entries).toHaveCount(catalog.length);
  for(const image of await entries.locator('img').all()){
    await image.scrollIntoViewIfNeeded();
    await expect.poll(()=>image.evaluate((element:HTMLImageElement)=>element.naturalWidth)).toBeGreaterThan(0);
  }
  await page.evaluate(()=>window.scrollTo(0,0));
  await page.screenshot({path:info.outputPath('premium-desktop.png'),fullPage:true});
  const search=page.getByRole('searchbox',{name:'Search designs'});
  await search.fill('Floral');
  await expect(entries).toHaveCount(1);
  const floral=entries.getByRole('link');
  await floral.focus();
  await page.keyboard.press('Enter');
  await expect(page).toHaveURL(/FLORAL_ROMANCE_CARD$/);
  await expect(page.getByRole('heading',{name:'Floral Romance'})).toBeVisible();
  await page.getByRole('link',{name:'All designs'}).click();
  await page.getByLabel('App language',{exact:true}).selectOption('hi');
  await page.setViewportSize({width:360,height:840});
  await page.getByRole('searchbox',{name:'डिज़ाइन खोजें'}).fill('स्वर्ण');
  await expect(entries.getByRole('heading',{name:'श्याम और स्वर्ण'})).toBeVisible();
  await expect(entries).toHaveCount(1);
  await page.getByRole('searchbox',{name:'डिज़ाइन खोजें'}).fill('');
  if(process.env.E2E_COMPLETE_CATALOG==='true'){
    await expect(entries.getByRole('heading',{name:'हरियाली से सजा विवाह'})).toBeVisible();
    await expect(entries.getByRole('heading',{name:'शाही मरून विवाह'})).toBeVisible();
  }
  for(const image of await entries.locator('img').all()){
    await image.scrollIntoViewIfNeeded();
    await expect.poll(()=>image.evaluate((element:HTMLImageElement)=>element.naturalWidth)).toBeGreaterThan(0);
  }
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(360);
  await page.evaluate(()=>window.scrollTo(0,0));
  await page.screenshot({path:info.outputPath('premium-mobile.png'),fullPage:true});
  if(process.env.E2E_COMPLETE_CATALOG==='true'){
    for(const [code,name] of [['BOTANICAL','हरियाली से सजा विवाह'],['ROYAL_MAROON','शाही मरून विवाह']]){
      await entries.getByRole('link',{name:new RegExp(name)}).click();
      await expect(page).toHaveURL(new RegExp(`/templates/${code}$`));
      const hindiPreview=page.waitForResponse(response=>response.url().endsWith(`/${code}/preview?language=hi`));
      await page.getByLabel('निमंत्रण की भाषा').selectOption('hi');
      expect((await hindiPreview).status()).toBe(200);
      const preview=page.getByRole('img',{name,exact:true});
      await expect.poll(()=>preview.evaluate((image:HTMLImageElement)=>image.naturalWidth)).toBe(1080);
      await expect(page.getByRole('link',{name:'इसे अपना बनाएँ'}))
        .toHaveAttribute('href',`/invitations/new?template=${code}&language=hi`);
      await page.getByRole('link',{name:'सभी डिज़ाइन'}).click();
    }
  }
});

test('premium variant resumes through Task 5 and plays a private browser render',async({page,request},info)=>{
  test.setTimeout(220000);
  await page.goto('/templates/FLORAL_ROMANCE_CARD');
  await page.getByRole('link',{name:'Open in Invitation Studio'}).click();
  await signIn(page);
  await page.getByRole('button',{name:'Create a draft'}).click();
  await expect(page.getByLabel('Invitation design')).toHaveValue('FLORAL_ROMANCE_CARD');
  await page.getByRole('radio',{name:/Card and video/}).check();
  await expect(page.getByLabel('Cinematic template')).toHaveValue('FLORAL_ROMANCE_01/1');
  await page.getByRole('button',{name:'Save and exit'}).click();
  await page.getByRole('link',{name:'Resume draft'}).first().click();
  await expect(page.getByLabel('Invitation design')).toHaveValue('FLORAL_ROMANCE_CARD');
  await expect(page.getByLabel('Cinematic template')).toHaveValue('FLORAL_ROMANCE_01/1');
  await page.getByRole('button',{name:'Next',exact:true}).click();
  await page.getByLabel('Bride’s name').fill('Anaya Sharma');
  await page.getByLabel('Groom’s name').fill('Kabir Dev');
  await page.getByLabel('Wedding date').fill('2099-02-15');
  await page.getByLabel('Venue',{exact:true}).fill('Surya Palace');
  await page.getByLabel('City',{exact:true}).fill('Jaipur');
  await page.getByRole('button',{name:'Next',exact:true}).click();
  await page.getByRole('button',{name:'Next',exact:true}).click();
  await page.getByRole('button',{name:'Next',exact:true}).click();
  await page.getByRole('button',{name:'Prepare private preview'}).click();
  await expect(page.getByRole('img',{name:'Still scene preview'})).toBeVisible();
  const submitted=page.waitForResponse(r=>r.url().endsWith('/finalize')&&r.request().method()==='POST');
  page.once('dialog',dialog=>dialog.accept());
  await page.getByRole('button',{name:'Generate invitation',exact:true}).click();
  const response=await submitted;
  expect(response.status()).toBe(202);
  const {invitationId,videoJobId}=await response.json() as {invitationId:number;videoJobId:string};
  const download=page.getByRole('button',{name:'Download MP4'});
  await expect(download).toBeVisible({timeout:165000});
  await page.getByRole('button',{name:'Load video for playback'}).click();
  const video=page.locator('video.video-playback');
  await expect.poll(()=>video.evaluate((element:HTMLVideoElement)=>element.videoWidth)).toBe(1080);
  await video.evaluate(async (element:HTMLVideoElement)=>{element.muted=true;await element.play();});
  await expect.poll(()=>video.evaluate((element:HTMLVideoElement)=>element.currentTime)).toBeGreaterThan(0);
  const file=page.waitForEvent('download');
  await download.click();
  await (await file).saveAs(info.outputPath('floral-browser.mp4'));
  const apiPath=`/api/v1/invitations/${invitationId}/cinematic/videos/${videoJobId}/content`;
  expect((await request.get(apiPath)).status()).toBe(401);
  const {accessToken}=await (await request.post('/api/v1/auth/login',{data:{login,password}})).json();
  expect((await request.get(apiPath,{headers:{Authorization:'Bearer '+accessToken,Range:'bytes=0-9'}})).status()).toBe(206);
  await page.getByRole('link',{name:'Cinematic Studio',exact:true}).click();
  await expect(page).toHaveURL(/\/cinematic$/);
  const choices=page.getByLabel('Cinematic template');
  await choices.selectOption('FLORAL_ROMANCE_01/1');
  await expect(choices).toHaveValue('FLORAL_ROMANCE_01/1');
});
