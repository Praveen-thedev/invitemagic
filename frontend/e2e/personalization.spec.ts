import {expect,test,type Page} from '@playwright/test';
import {readFile,writeFile} from 'node:fs/promises';

const photo=process.env.E2E_PERSONALIZATION_PHOTO;
test.skip(process.env.E2E_PERSONALIZATION!=='true'||!photo,'Requires a disposable video-enabled fixture and synthetic photo');

async function signIn(page:Page,credentials:{login:string;password:string}) {
  await page.getByLabel('Email address').fill(credentials.login);
  await page.getByLabel('Password',{exact:true}).fill(credentials.password);
  await page.getByRole('button',{name:'Sign in',exact:true}).click();
}

for(const language of ['en','hi'] as const) test(`personalized Floral Romance generates an approved card and film (${language})`,async({page,request},info)=>{
  test.setTimeout(280000);
  const hi=language==='hi';
  const credentials={login:`portrait-${crypto.randomUUID()}@example.test`,password:`${crypto.randomUUID()}Aa9!`};
  expect((await request.post('/api/v1/auth/register',{data:{...credentials,displayName:'Portrait fixture',phoneNumber:`56${Date.now()}`}})).status()).toBe(201);
  const {accessToken}=await (await request.post('/api/v1/auth/login',{data:credentials})).json();
  const headers={Authorization:`Bearer ${accessToken}`};
  const created=await request.post('/api/v1/studio/drafts',{headers});
  expect(created.status()).toBe(201);
  const draft=await created.json();
  const root=`/api/v1/studio/drafts/${draft.id}`;
  const details={...draft.payload,format:'BOTH',cardTemplate:'FLORAL_ROMANCE_CARD',videoTemplate:'FLORAL_ROMANCE_01',videoVersion:1,
    bride:hi?'अनाया श्रीवास्तव':'Anaya Sharma',groom:hi?'कबीर Dev':'Kabir Dev',date:'2099-02-15',venue:'Gulmohar Courtyard',city:'Jaipur',
    cardLanguage:language,captionLanguage:language,sceneLanguage:language};
  expect((await request.put(root,{headers,data:{revision:0,step:'personalize',payload:details}})).status()).toBe(200);
  await page.goto(`/invitations/studio/${draft.id}/personalize`);
  await signIn(page,credentials);
  await page.getByRole('checkbox',{name:/I have permission to use this photo/}).check();
  const upload=async()=>{
    await page.getByLabel('Choose couple photo').setInputFiles(photo!);
    const start=Date.now();
    await page.getByRole('button',{name:'Upload private photo'}).click();
    await expect(page.getByRole('img',{name:'Square crop of your portrait'})).toBeVisible();
    return Date.now()-start;
  };
  let uploadMs=await upload();
  if(hi){
    const removed=page.waitForResponse(response=>response.request().method()==='DELETE'&&response.url().includes('/photos/'));
    await page.getByRole('button',{name:'Remove photo',exact:true}).click();
    expect((await removed).status()).toBe(204);
    await expect(page.getByRole('img',{name:'Square crop of your portrait'})).toHaveCount(0);
    uploadMs=await upload();
  }
  await page.getByLabel('Zoom (%)').fill('145');
  await page.getByRole('button',{name:'Reset crop',exact:true}).click();
  await expect(page.getByLabel('Zoom (%)')).toHaveValue('100');
  await page.getByLabel('Zoom (%)').fill('113');
  await page.getByLabel('Across (%)').fill('45');
  await page.getByLabel('Down (%)').fill('36');
  await page.getByRole('radio',{name:'Lavender garden'}).check();
  await page.getByLabel('Lettering').selectOption('LORA_ITALIC');
  await page.getByLabel('Wedding monogram').selectOption(hi?'CUSTOM':'AUTO');
  if(hi)await page.getByRole('textbox',{name:'Custom initials',exact:true}).fill('अ · क');
  const family=hi?'श्रीवास्तव परिवार के साथ':'With the Sharma family';
  await page.getByLabel('First family line (optional)').fill(family);
  await page.getByLabel('Second family line (optional)').fill(hi?'देव परिवार के साथ':'With the Dev family');
  await expect.poll(async()=> (await (await request.get(root,{headers})).json()).payload.personalization?.secondFamily)
    .toBe(hi?'देव परिवार के साथ':'With the Dev family');
  const saved=await (await request.get(root,{headers})).json();
  const privatePhoto=`${root}/photos/${saved.payload.personalization.photo}`;
  expect((await request.get(privatePhoto)).status()).toBe(401);
  const normalized=await request.get(privatePhoto,{headers});
  expect(normalized.headers()['content-type']).toContain('image/jpeg');
  const normalizedBytes=(await normalized.body()).length;
  await page.reload();
  await signIn(page,credentials);
  await expect(page.getByLabel('Zoom (%)')).toHaveValue('113');
  await expect(page.getByRole('img',{name:'Square crop of your portrait'})).toBeVisible();
  if(hi) {
    await page.setViewportSize({width:390,height:860});
    await page.getByLabel('App language').selectOption('hi');
  } else await page.setViewportSize({width:1280,height:960});
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(hi?390:1280);
  await page.locator('.design-personalization').screenshot({path:info.outputPath(hi?'personalization-mobile.png':'personalization-desktop.png')});
  await page.getByRole('button',{name:hi?'आगे':'Next',exact:true}).click();
  const reviewed=page.waitForResponse(response=>response.url().endsWith('/preview')&&response.request().method()==='POST');
  const reviewStart=Date.now();
  await page.getByRole('button',{name:hi?'निजी पूर्वावलोकन तैयार करें':'Prepare private preview'}).click();
  const preview=await reviewed;
  const reviewMs=Date.now()-reviewStart;
  expect(preview.status()).toBe(200);
  const {fingerprint}=await preview.json();
  for(const [name,path] of [['card-preview','card'],['opening-preview','scenes/opening']]){
    const shot=await request.get(`${root}/preview/${path}?fingerprint=${fingerprint}`,{headers});
    expect(shot.status()).toBe(200);
    await writeFile(info.outputPath(`${language}-${name}.png`),await shot.body());
  }
  const submitting=page.waitForResponse(response=>response.url().endsWith('/finalize')&&response.request().method()==='POST');
  page.once('dialog',dialog=>dialog.accept());
  await page.getByRole('button',{name:hi?'निमंत्रण बनाएँ':'Generate invitation',exact:true}).click();
  const submitted=await submitting;
  expect(submitted.status()).toBe(202);
  const {invitationId,videoJobId}=await submitted.json();
  expect(videoJobId).toBeTruthy();
  const invitation=`/api/v1/invitations/${invitationId}`;
  for(const [path,extension] of [['image','png'],['pdf','pdf']]){
    const asset=await request.get(`${invitation}/${path}`,{headers});
    expect(asset.status()).toBe(200);
    await writeFile(info.outputPath(`${language}-invitation.${extension}`),await asset.body());
  }
  const movie=`${invitation}/cinematic/videos/${videoJobId}`;
  await expect.poll(async()=> (await (await request.get(movie,{headers})).json()).status,{timeout:175000}).toBe('COMPLETED');
  const job=await (await request.get(movie,{headers})).json();
  await writeFile(info.outputPath(`${language}-measurements.json`),JSON.stringify({uploadMs,reviewMs,normalizedBytes,
    encodeMs:Date.parse(job.finishedAt)-Date.parse(job.startedAt)},null,2));
  const film=await request.get(movie+'/download',{headers});
  expect(film.status()).toBe(200);
  await writeFile(info.outputPath(`${language}-invitation.mp4`),await film.body());
  expect((await request.delete(privatePhoto,{headers})).status()).toBe(409);
  if(!hi) {
    const site=invitation+'/microsite';
    const slug='portrait-'+crypto.randomUUID().slice(0,8);
    const draft={slug,theme:'FLORAL_ROMANCE',locale:'en',names:true,date:true,venue:false,ceremonies:[],
      ceremonyVenues:false,ceremonyDirections:false,card:false,rsvp:false};
    expect((await request.put(site,{headers,data:{version:0,draft}})).status()).toBe(200);
    const publish=async(version:number)=>{
      const preview=await (await request.post(site+'/preview',{headers})).json();
      const response=await request.post(site+'/publish',{headers:{...headers,'Idempotency-Key':crypto.randomUUID()},data:{version,fingerprint:preview.fingerprint}});
      expect(response.status()).toBe(200);return response.json();
    };
    const old=await publish(1);
    const publicSite=`/api/v1/public/weddings/${slug}`;
    expect((await request.put(site,{headers,data:{version:2,draft:{...draft,card:true,videoJob:videoJobId}}})).status()).toBe(200);
    expect((await request.get(publicSite+'/assets/png?revision='+old.revision)).status()).toBe(404);
    const live=await publish(3);
    const content=await (await request.get(publicSite)).text();
    expect(content).not.toContain(family);
    expect(content).not.toContain(saved.payload.personalization.photo);
    const asset=publicSite+'/assets/video?revision='+live.revision;
    expect((await request.get(asset,{headers:{Range:'bytes=0-10'}})).status()).toBe(206);
    expect((await request.get(privatePhoto)).status()).toBe(401);
    expect((await request.post(site+'/unpublish',{headers,data:{version:4}})).status()).toBe(200);
    expect((await request.get(asset)).status()).toBe(404);
  }
});

test('Black and Gold renders its curated styles and rejects a portrait',async({page,request},info)=>{
  test.setTimeout(220000);
  const credentials={login:`deco-${crypto.randomUUID()}@example.test`,password:`${crypto.randomUUID()}Aa9!`};
  expect((await request.post('/api/v1/auth/register',{data:{...credentials,displayName:'Art Deco fixture',phoneNumber:`57${Date.now()}`}})).status()).toBe(201);
  const {accessToken}=await (await request.post('/api/v1/auth/login',{data:credentials})).json();
  const headers={Authorization:`Bearer ${accessToken}`};
  const draft=await (await request.post('/api/v1/studio/drafts',{headers})).json();
  const root=`/api/v1/studio/drafts/${draft.id}`;
  const payload={...draft.payload,format:'BOTH',cardTemplate:'BLACK_GOLD_CARD',videoTemplate:'BLACK_GOLD_01',videoVersion:1,
    bride:'Anaya Sharma',groom:'कबीर Dev',date:'2099-02-15',venue:'Gulmohar Courtyard',city:'Jaipur'};
  expect((await request.put(root,{headers,data:{revision:0,step:'personalize',payload}})).status()).toBe(200);
  await page.goto(`/invitations/studio/${draft.id}/personalize`);
  await signIn(page,credentials);
  await expect(page.getByLabel('Choose couple photo')).toHaveCount(0);
  await page.getByRole('radio',{name:'Midnight copper'}).check();
  await page.getByLabel('Lettering').selectOption('LORA_ITALIC');
  await page.getByLabel('Wedding monogram').selectOption('AUTO');
  await expect.poll(async()=> (await (await request.get(root,{headers})).json()).payload.personalization?.monogram).toBe('AUTO');
  await page.getByLabel('Wedding monogram').selectOption('CUSTOM');
  await page.getByRole('textbox',{name:'Custom initials',exact:true}).fill('A · क');
  await page.getByLabel('First family line (optional)').fill('श्रीवास्तव परिवार के साथ');
  await page.getByLabel('Second family line (optional)').fill('With the Dev family');
  await expect.poll(async()=> (await (await request.get(root,{headers})).json()).payload.personalization?.secondFamily)
    .toBe('With the Dev family');
  await page.locator('.design-personalization').screenshot({path:info.outputPath('black-gold-controls.png')});
  const prohibited=await request.post(root+'/photos',{headers:{...headers,'Content-Type':'application/octet-stream',
    'Idempotency-Key':crypto.randomUUID(),'X-Photo-Consent':'true'},data:await readFile(photo!)});
  expect(prohibited.status()).toBe(400);
  const {revision}=await (await request.get(root,{headers})).json();
  const reviewed=await request.post(root+'/preview',{headers,data:{revision}});
  expect(reviewed.status()).toBe(200);
  const {fingerprint}=await reviewed.json();
  const result=await request.post(root+'/finalize',{headers:{...headers,'Idempotency-Key':draft.id},data:{revision,fingerprint}});
  expect(result.status()).toBe(202);
  const {invitationId,videoJobId}=await result.json();
  const invitation=`/api/v1/invitations/${invitationId}`;
  for(const [route,extension] of [['image','png'],['pdf','pdf']]){
    const file=await request.get(`${invitation}/${route}`,{headers});
    expect(file.status()).toBe(200);
    await writeFile(info.outputPath(`deco-invitation.${extension}`),await file.body());
  }
  const movie=`${invitation}/cinematic/videos/${videoJobId}`;
  await expect.poll(async()=> (await (await request.get(movie,{headers})).json()).status,{timeout:175000}).toBe('COMPLETED');
  const film=await request.get(movie+'/download',{headers});
  expect(film.status()).toBe(200);
  await writeFile(info.outputPath('deco-invitation.mp4'),await film.body());
});
