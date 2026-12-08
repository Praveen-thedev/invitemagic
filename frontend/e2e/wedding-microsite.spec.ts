import {expect,test,type APIRequestContext,type Page} from '@playwright/test';
import {writeFile} from 'node:fs/promises';

const login=process.env.CEREMONY_TEST_LOGIN;
const password=process.env.CEREMONY_TEST_PASSWORD;
test.skip(process.env.E2E_MICROSITE!=='true'||!login||!password,'Requires a disposable video-enabled microsite fixture');

const slug='anaya-kabir-jaipur';
const publicApi=`/api/v1/public/weddings/${slug}`;
const story='A shared love of long walks and slow Sunday breakfasts brought us together. We are bringing our closest people to Jaipur for a weekend of music, colour and celebration.';
const dateAfter=(days:number)=>new Date(Date.now()+days*86400000).toISOString().slice(0,10);

async function seed(request:APIRequestContext) {
  const credentials={login:`website-${crypto.randomUUID()}@example.test`,password:`${crypto.randomUUID()}Aa9!`};
  const created=await request.post('/api/v1/auth/register',{data:{...credentials,displayName:'Website fixture',phoneNumber:`77${Date.now()}`}});
  expect(created.status()).toBe(201);
  const signed=await request.post('/api/v1/auth/login',{data:credentials});
  expect(signed.status()).toBe(200);
  const {accessToken}=await signed.json();
  const headers={Authorization:`Bearer ${accessToken}`};
  const invited=await request.post('/api/v1/invitations',{headers:{...headers,'Idempotency-Key':crypto.randomUUID()},data:{
    brideName:'Anaya Sharma',groomName:'Kabir Dev',weddingDate:dateAfter(131),venue:'Gulmohar Courtyard',city:'Jaipur',
    templateCode:'FLORAL_ROMANCE_CARD',language:'en',
  }});
  expect(invited.status()).toBe(201);
  const {invitationId}=await invited.json();
  const owner=`/api/v1/invitations/${invitationId}`;
  const events=[{title:'Mehendi in the garden',ceremonyType:'MEHENDI',ceremonyDate:dateAfter(130),startTime:'16:00',
    venueName:'Gulmohar Garden',city:'Jaipur',mapUrl:'https://www.google.com/maps/search/?api=1&query=Jaipur'},
  {title:'The wedding ceremony',ceremonyType:'WEDDING',ceremonyDate:dateAfter(131),startTime:'17:30',venueName:'Gulmohar Courtyard'},
  {title:'Private family breakfast',ceremonyType:'CUSTOM',ceremonyDate:dateAfter(131),startTime:'08:00'}];
  for(const [scheduleVersion,event] of events.entries()){
    const saved=await request.post(`${owner}/ceremonies`,{headers,data:{...event,scheduleVersion}});
    expect(saved.status()).toBe(201);
  }
  expect((await request.patch(`${owner}/rsvp-settings`,{headers,data:{enabled:true,maxPartySize:2}})).status()).toBe(200);
  expect((await request.post(`${owner}/guests`,{headers,data:{guestName:'Synthetic Guest',email:'guest-qa@example.test',invitedSeats:2}})).status()).toBe(201);
  const options={templateCode:'FLORAL_ROMANCE_01',templateVersion:1,locale:'en',includeHashtag:false,ceremonyIds:[]};
  const storyboard=await request.post(`${owner}/cinematic/storyboard`,{headers,data:options});
  expect(storyboard.status()).toBe(200);
  const {snapshotFingerprint}=await storyboard.json();
  const queued=await request.post(`${owner}/cinematic/videos`,{headers:{...headers,'Idempotency-Key':crypto.randomUUID()},
    data:{options,snapshotFingerprint,musicCode:null}});
  expect(queued.status()).toBe(202);
  const {id:job}=await queued.json();
  return {invitationId,owner,headers,job,credentials};
}

async function authenticate(page:Page,credentials:{login:string;password:string}) {
  await page.getByLabel('Email address').fill(credentials.login);
  await page.getByLabel('Password',{exact:true}).fill(credentials.password);
  await page.getByRole('button',{name:'Sign in',exact:true}).click();
}

async function saveDraft(page:Page) {
  await page.getByRole('button',{name:'Save website draft'}).click();
  await expect(page.getByText('Draft saved',{exact:true})).toBeVisible();
}

async function publish(page:Page,republish=false) {
  await page.getByRole('button',{name:'Private preview',exact:true}).click();
  await page.getByRole('checkbox',{name:/I approve the content and files/}).check();
  const submitted=page.waitForResponse(response=>response.url().endsWith('/microsite/publish')&&response.request().method()==='POST');
  await page.getByRole('button',{name:republish?'Republish website':'Publish website',exact:true}).click();
  expect((await submitted).status()).toBe(200);
  await expect(page.getByRole('link',{name:/Open live website/})).toBeVisible();
  await expect(page.getByRole('checkbox',{name:/I approve the content and files/})).toHaveCount(0);
}

test('owner publishes a reviewed website, guests use approved assets and RSVP, and revocation closes public access',async({page,browser,request},info)=>{
  test.setTimeout(275000);
  const seeded=await seed(request);
  await page.goto(`/invitations/${seeded.invitationId}`);
  await authenticate(page,seeded.credentials);
  await page.getByRole('link',{name:'Wedding Website',exact:true}).click();
  await page.context().grantPermissions(['clipboard-read','clipboard-write']);
  await page.getByRole('textbox',{name:'Website address',exact:true}).fill(slug);
  await expect(page.getByRole('radio',{name:'Floral Romance'})).toBeChecked();
  await page.getByRole('checkbox',{name:'Show both names'}).check();
  await page.getByRole('checkbox',{name:'Show the wedding date'}).check();
  await page.getByRole('checkbox',{name:'Show the main venue and city'}).check();
  await page.getByLabel('Main venue directions URL (optional)').fill('https://www.google.com/maps/search/?api=1&query=Jaipur');
  await page.getByLabel('Countdown start time (optional)').fill('17:30');
  await expect(page.getByLabel('Countdown time zone',{exact:true})).toHaveValue('Asia/Kolkata');
  await page.getByLabel('Our story (optional)').fill(story);
  await page.getByLabel('Closing message (optional)').fill('We cannot wait to celebrate with you.');
  await page.getByLabel('Wedding hashtag (optional)').fill('#AnayaAndKabir');
  await page.getByRole('checkbox',{name:/Mehendi in the garden/}).check();
  await page.getByRole('checkbox',{name:/The wedding ceremony/}).check();
  await page.getByRole('checkbox',{name:'Show selected ceremony venues and addresses'}).check();
  await page.getByRole('checkbox',{name:'Show saved directions for selected ceremonies'}).check();
  await page.getByRole('checkbox',{name:/Share the current digital card/}).check();
  await page.getByRole('checkbox',{name:'Allow RSVPs from personal guest links'}).check();
  await expect.poll(async()=>{
    const response=await request.get(`${seeded.owner}/cinematic/videos/${seeded.job}`,{headers:seeded.headers});
    return (await response.json()).status;
  },{timeout:165000}).toBe('COMPLETED');
  await page.getByRole('button',{name:'Refresh videos'}).click();
  await page.getByLabel('Approve a completed cinematic video').selectOption(seeded.job);
  await saveDraft(page);
  await page.reload();
  await authenticate(page,seeded.credentials);
  await expect(page).toHaveURL(/\/website$/);
  await expect(page.getByLabel('Our story (optional)')).toHaveValue(story);
  await page.getByRole('link',{name:'Cinematic Studio',exact:true}).click();
  await page.goBack();
  await expect(page.getByRole('link',{name:'Wedding Website',exact:true})).toHaveAttribute('aria-current','page');
  const before=await request.get(publicApi);
  expect(before.status()).toBe(404);
  expect(before.headers()['x-robots-tag']).toBe('noindex, nofollow');
  expect((await request.get(`/w/${slug}`)).status()).toBe(404);
  await publish(page);
  await page.getByRole('button',{name:'Copy website link',exact:true}).click();
  const address=await page.evaluate(()=>navigator.clipboard.readText());
  expect(address).toBe(`${process.env.E2E_BACKEND_URL}/w/${slug}`);
  const whatsapp=await page.getByRole('link',{name:'Share on WhatsApp'}).getAttribute('href');
  expect(new URL(whatsapp!).searchParams.get('text')).toBe(address);

  const desktop=await browser.newContext({viewport:{width:1366,height:900},acceptDownloads:true});
  const guest=await desktop.newPage();
  const navigation=await guest.goto(address);
  expect(navigation?.status()).toBe(200);
  expect(navigation?.headers()['content-security-policy']).toContain("media-src 'self'");
  await expect(guest.locator('meta[name="robots"]')).toHaveAttribute('content','noindex, nofollow');
  await expect(guest.getByRole('heading',{name:/Anaya Sharma.*Kabir Dev/})).toBeVisible();
  await expect(guest.getByText(story)).toBeVisible();
  await expect(guest.getByText('Private family breakfast')).toHaveCount(0);
  await expect(guest.getByText('Synthetic Guest')).toHaveCount(0);
  await expect(guest.getByText('Use the personal link from your hosts to RSVP.')).toBeVisible();
  expect((await guest.getByRole('link',{name:/Get directions/}).first().getAttribute('href'))?.startsWith('https://')).toBeTruthy();
  const published=await (await request.get(publicApi)).json();
  const query=`?revision=${published.revision}`;
  const media=`${publicApi}/assets/video${query}`;
  const ranged=await request.get(media,{headers:{Range:'bytes=0-15'}});
  expect(ranged.status()).toBe(206);
  expect((await ranged.body()).byteLength).toBe(16);
  expect((await request.get(media,{headers:{Range:'bytes=0-1,3-4'}})).status()).toBe(416);
  expect((await request.head(media)).status()).toBe(200);
  const player=guest.getByLabel('Wedding film',{exact:true});
  await player.evaluate(async (video:HTMLVideoElement)=>{video.muted=true;await video.play();});
  await expect.poll(()=>player.evaluate((video:HTMLVideoElement)=>video.currentTime)).toBeGreaterThan(0);
  expect(await player.evaluate((video:HTMLVideoElement)=>video.videoWidth)).toBe(1080);
  await player.evaluate((video:HTMLVideoElement)=>{video.pause();video.currentTime=0;});
  const cardDownload=guest.waitForEvent('download');
  await guest.getByRole('link',{name:'Save PDF',exact:true}).click();
  await (await cardDownload).saveAs(info.outputPath('microsite-card.pdf'));
  await writeFile(info.outputPath('microsite-video.mp4'),await (await request.get(media)).body());
  const png=guest.getByRole('img',{name:'Digital invitation'});
  await png.scrollIntoViewIfNeeded();
  await expect.poll(()=>png.evaluate((image:HTMLImageElement)=>image.naturalWidth)).toBe(1080);
  await guest.evaluate(()=>window.scrollTo(0,0));
  await guest.screenshot({path:info.outputPath('website-desktop.png'),fullPage:true});

  await page.getByRole('link',{name:'Guest list',exact:true}).click();
  await page.getByRole('row',{name:/Synthetic Guest/}).getByRole('button',{name:'Invite',exact:true}).click();
  await page.getByRole('button',{name:'Create personal link'}).click();
  await page.getByRole('button',{name:'Copy personalized website link'}).click();
  const guestAddress=await page.evaluate(()=>navigator.clipboard.readText());
  const token=new URLSearchParams(new URL(guestAddress).hash.slice(1)).get('guest');
  expect(token).toMatch(/^[A-Za-z0-9_-]{43}$/);
  expect((await request.get(`${publicApi}/guest`,{headers:{'X-Wedding-Guest':'A'.repeat(43)}})).status()).toBe(404);
  await guest.goto(guestAddress);
  await guest.getByLabel('Number attending').fill('2');
  await guest.getByRole('button',{name:'Send response'}).click();
  await expect(guest.getByText('Thank you. Your response has been recorded.')).toBeVisible();
  const summary=await request.get(`${seeded.owner}/rsvps/summary`,{headers:seeded.headers});
  expect((await summary.json()).confirmedAttendees).toBe(2);

  await page.goBack();
  await expect(page).toHaveURL(/\/website$/);
  await page.getByLabel('Guest page language').selectOption('hi');
  await page.getByLabel('Our story (optional)').fill('जयपुर में संगीत, रंग और अपने प्रिय लोगों के साथ हम यह दिन मनाएँगे।');
  await page.getByLabel('Closing message (optional)').fill('हम आप सभी से मिलने के लिए उत्सुक हैं।');
  await saveDraft(page);
  expect((await (await request.get(publicApi)).json()).content.story).toBe(story);
  await publish(page,true);
  expect((await request.get(media)).status()).toBe(404);
  const second=await (await request.get(publicApi)).json();
  expect(second.content.locale).toBe('hi');
  await page.getByRole('button',{name:'Unpublish website',exact:true}).click({trial:true});
  page.once('dialog',dialog=>dialog.accept());
  await page.getByRole('button',{name:'Unpublish website',exact:true}).click();
  await expect(page.getByRole('link',{name:/Open live website/})).toHaveCount(0);
  expect((await request.get(publicApi)).status()).toBe(404);
  for(const kind of ['png','pdf','video'])
    expect((await request.get(`${publicApi}/assets/${kind}?revision=${second.revision}`)).status()).toBe(404);
  expect((await request.get(`${publicApi}/guest`,{headers:{'X-Wedding-Guest':token!}})).status()).toBe(404);
  expect((await guest.reload())?.status()).toBe(404);
  await expect(guest.getByRole('heading',{name:'This wedding website is unavailable'})).toBeVisible();

  // Leave the synthetic fixture published after proving its revocation.
  await publish(page);
  const mobile=await browser.newContext({viewport:{width:360,height:830},isMobile:true,deviceScaleFactor:1,hasTouch:true});
  const phone=await mobile.newPage();
  await phone.goto(address);
  await expect(phone.locator('html')).toHaveAttribute('lang','hi');
  await expect(phone.getByRole('heading',{name:'विवाह का कार्यक्रम'})).toBeVisible();
  await expect.poll(()=>phone.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(360);
  const mobileCard=phone.getByRole('img',{name:'डिजिटल निमंत्रण'});
  await mobileCard.scrollIntoViewIfNeeded();
  await expect.poll(()=>mobileCard.evaluate((image:HTMLImageElement)=>image.naturalWidth)).toBe(1080);
  await phone.evaluate(()=>window.scrollTo(0,0));
  await phone.screenshot({path:info.outputPath('website-mobile.png'),fullPage:true});
  await writeFile(info.outputPath('website-url.txt'),address+'\n');
  await desktop.close();await mobile.close();
});
