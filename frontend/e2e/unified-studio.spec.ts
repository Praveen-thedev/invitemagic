import {test,expect,type Page} from '@playwright/test';

const login=process.env.CEREMONY_TEST_LOGIN;
const password=process.env.CEREMONY_TEST_PASSWORD;
const base='/api/v1/studio/drafts';
test.skip(!login||!password||process.env.E2E_UNIFIED_STUDIO!=='true','Requires a guarded Studio browser fixture');
test.describe.configure({mode:'serial',timeout:210000});

async function signIn(page:Page,hindi=false){
  await page.getByLabel(hindi?'ईमेल पता':'Email address').fill(login!);
  await page.getByLabel(hindi?'पासवर्ड':'Password',{exact:true}).fill(password!);
  await page.getByRole('button',{name:hindi?'साइन इन करें':'Sign in',exact:true}).click();
}

async function newDraft(page:Page,video:boolean){
  await page.goto('/invitations/new/studio');
  await signIn(page);
  await page.getByRole('button',{name:'Create a draft'}).click();
  await expect(page).toHaveURL(/\/invitations\/studio\/[a-f0-9-]+\/design$/);
  const id=new URL(page.url()).pathname.split('/')[3];
  await expect(page.getByRole('radio',{name:/Video only/})).toBeDisabled();
  if(video)await page.getByRole('radio',{name:/Card and video/}).check();
  await page.getByLabel('Invitation design').selectOption('ROYAL_GOLD');
  if(video)await page.getByLabel('Cinematic template').selectOption('ROYAL_PALACE_01/1');
  await page.getByRole('button',{name:'Next',exact:true}).click();
  await expect(page.getByRole('link',{name:/Couple and wedding/})).toHaveAttribute('aria-current','step');
  await page.getByLabel('Bride’s name').fill('अनाया');
  await page.getByLabel('Groom’s name').fill('Kabir');
  await page.getByLabel('Wedding date').fill('2099-02-15');
  await page.getByLabel('Venue',{exact:true}).fill('Surya Palace');
  await page.getByLabel('City',{exact:true}).fill('Jaipur');
  await page.getByRole('button',{name:'Save and exit'}).click();
  await expect(page).toHaveURL(/\/invitations\/new\/studio$/);
  await page.getByRole('link',{name:'Resume draft'}).first().click();
  await expect(page).toHaveURL(new RegExp(id+'/couple$'));
  await expect(page.getByLabel('Bride’s name')).toHaveValue('अनाया');
  await page.getByRole('button',{name:'Next',exact:true}).click();
  if(video){
    await page.getByRole('button',{name:'Add ceremony'}).click();
    await page.getByLabel('Ceremony title').fill('Garden Haldi');
    await page.getByLabel('Start time').fill('17:00');
    await page.getByLabel('End time').fill('18:00');
  }
  await page.getByRole('button',{name:'Next',exact:true}).click();
  await expect(page).toHaveURL(new RegExp(id+'/personalize$'));
  await page.getByLabel('Invitation language').selectOption('hi');
  await page.getByLabel('Message language').selectOption('hi-Latn');
  if(video){
    await page.getByLabel('Scene language').selectOption('hi');
    await page.getByLabel('Background music').selectOption('PALACE_DUSK_V1');
  }
  const caption=page.waitForResponse(response=>response.url().endsWith(base+'/'+id+'/preview/caption'));
  await page.getByRole('button',{name:'Preview caption'}).click();
  expect((await caption).status()).toBe(200);
  await page.getByRole('button',{name:'Next',exact:true}).click();
  await page.getByRole('button',{name:'Prepare private preview'}).click();
  const card=page.getByRole('img',{name:'Private card preview'});
  await expect(card).toBeVisible({timeout:30000});
  if(video)await expect(page.getByRole('img',{name:'Still scene preview'})).toBeVisible({timeout:30000});
  return id;
}

async function generate(page:Page,id:string){
  const claim=page.waitForResponse(response=>response.url().endsWith(base+'/'+id+'/finalize'));
  page.once('dialog',dialog=>dialog.accept());
  await page.getByRole('button',{name:'Generate invitation',exact:true}).click();
  const response=await claim;
  expect(response.status()).toBe(202);
  const draft=await response.json() as {id:string;revision:number;fingerprint:string;invitationId:number;videoJobId:string|null};
  await expect(page).toHaveURL(/\/generation$/);
  return draft;
}

test('CARD draft resumes, previews privately and exports a real card',async({page,request},testInfo)=>{
  const id=await newDraft(page,false);
  expect((await request.get(base+'/'+id)).status()).toBe(401);
  const draft=await generate(page,id);
  expect(draft.videoJobId).toBeNull();
  for(const kind of ['PNG','PDF']){
    const downloading=page.waitForEvent('download');
    await page.getByRole('button',{name:'Download '+kind}).click();
    await (await downloading).saveAs(testInfo.outputPath('studio-card.'+kind.toLowerCase()));
  }
  await expect(page.getByRole('link',{name:'Open text in WhatsApp'})).toHaveAttribute('href',/^https:\/\/wa.me\//);
  await page.getByRole('link',{name:'Open invitation',exact:true}).click();
  await expect(page.getByRole('link',{name:'Overview'})).toHaveAttribute('aria-current','page');
});

test('BOTH renders once, resumes progress after refresh and downloads MP4',async({page,request},testInfo)=>{
  await page.setViewportSize({width:1280,height:900});
  const id=await newDraft(page,true);
  await page.evaluate(()=>window.scrollTo(0,0));
  await page.screenshot({path:testInfo.outputPath('unified-studio-desktop.png'),fullPage:true});
  const draft=await generate(page,id);
  expect(draft.videoJobId).toBeTruthy();
  const signInResponse=await request.post('/api/v1/auth/login',{data:{login,password}});
  const {accessToken}=await signInResponse.json() as {accessToken:string};
  const headers={Authorization:'Bearer '+accessToken,'Idempotency-Key':id};
  const replay=await request.post(base+'/'+id+'/finalize',{headers,data:{revision:draft.revision,fingerprint:draft.fingerprint}});
  expect(replay.status()).toBe(202);
  expect(await replay.json()).toMatchObject({invitationId:draft.invitationId,videoJobId:draft.videoJobId});
  const output='/api/v1/invitations/'+draft.invitationId;
  expect((await (await request.get(output+'/cinematic/videos',{headers})).json()).jobs).toHaveLength(1);
  expect(await (await request.get(output+'/share-links',{headers})).json()).toEqual([]);
  await page.getByLabel('App language',{exact:true}).selectOption('hi');
  await page.reload();
  await signIn(page,true);
  await expect(page).toHaveURL(new RegExp(id+'/generation$'));
  await page.setViewportSize({width:360,height:850});
  const download=page.getByRole('button',{name:'MP4 डाउनलोड करें'});
  await expect(download).toBeVisible({timeout:155000});
  expect(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth)).toBe(true);
  await page.getByRole('button',{name:'चलाने के लिए वीडियो लोड करें'}).click();
  const video=page.locator('video.video-playback');
  await expect.poll(()=>video.evaluate((element:HTMLVideoElement)=>element.videoWidth)).toBe(1080);
  await video.evaluate(async (element:HTMLVideoElement)=>{element.muted=true;await element.play();});
  await expect.poll(()=>video.evaluate((element:HTMLVideoElement)=>element.currentTime)).toBeGreaterThan(0);
  const saved=page.waitForEvent('download');
  await download.click();
  await (await saved).saveAs(testInfo.outputPath('studio-video.mp4'));
  await page.evaluate(()=>window.scrollTo(0,0));
  await page.screenshot({path:testInfo.outputPath('unified-studio-mobile.png'),fullPage:true});
});
