import {test,expect,type Page} from '@playwright/test';
import {randomUUID} from 'node:crypto';
import {appendFile} from 'node:fs/promises';
test('real backend: registration to invitation, guests, sharing, RSVP, downloads and ownership',async({page,request,browser})=>{
  const suffix=randomUUID(),login=`frontend-e2e-${suffix}@example.test`,other=`frontend-e2e-${randomUUID()}@example.test`;
  const password=randomUUID()+'Az9!',phone='9'+String(Date.now()),phoneB='8'+String(Date.now());
  await appendFile('.e2e-fixture-accounts',`${login}\n${other}\n`);
  const signIn=async(target:Page,email:string)=>{await target.getByLabel('Email address').fill(email);await target.getByLabel('Password',{exact:true}).fill(password);await target.getByRole('button',{name:'Sign in',exact:true}).click();};
  await page.goto('/');await expect(page.getByRole('heading',{name:/An invitation/})).toBeVisible();
  await page.screenshot({path:'test-results/landing-desktop.png',fullPage:true});
  await page.setViewportSize({width:360,height:800});
  expect(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth)).toBe(true);
  await page.getByRole('link',{name:'Skip to content'}).focus();await page.keyboard.press('Enter');await expect(page.locator('main')).toBeFocused();
  await page.getByRole('heading',{name:/An invitation/}).click();
  await page.screenshot({path:'test-results/landing-mobile.png',fullPage:true});
  await page.setViewportSize({width:1280,height:900});await page.goto('/templates');
  await expect(page.locator('a[href="/templates/ROYAL_GOLD"]')).toBeVisible();
  await page.screenshot({path:'test-results/templates-desktop.png',fullPage:true});
  await page.goto('/register');await page.getByLabel('Your name').fill('Frontend Test');await page.getByLabel('Phone number').fill(phone);
  await page.getByLabel('Email address').fill(login);await page.getByLabel('Password',{exact:true}).fill(password);await page.getByRole('button',{name:'Create account',exact:true}).click();
  await expect(page).toHaveURL(/\/login$/);await signIn(page,login);await expect(page).toHaveURL(/\/dashboard$/);
  const otherRegistration=await request.post('/api/v1/auth/register',{data:{login:other,password,displayName:'Other Test',phoneNumber:phoneB}});expect(otherRegistration.status()).toBe(201);
  const authA=await (await request.post('/api/v1/auth/login',{data:{login,password}})).json() as {accessToken:string};
  const authB=await (await request.post('/api/v1/auth/login',{data:{login:other,password}})).json() as {accessToken:string};
  const privateHeaders={Authorization:`Bearer ${authA.accessToken}`};
  await page.getByRole('link',{name:'Create an invitation',exact:false}).click();await page.getByLabel('Bride’s name').fill('Riya');await page.getByLabel('Groom’s name').fill('Arjun');
  await page.getByLabel('Wedding date').fill('2099-02-15');await page.getByLabel('Venue',{exact:true}).fill('Test Palace');await page.getByLabel('City',{exact:true}).fill('Delhi');
  await page.getByLabel('Invitation design').selectOption('ROYAL_GOLD');await page.getByRole('button',{name:'Generate invitation'}).click();
  await expect(page).toHaveURL(/\/invitations\/\d+$/,{timeout:45000});const invitationId=new URL(page.url()).pathname.split('/').pop()!;
  await expect(page.getByAltText('Your generated wedding invitation')).toBeVisible();
  await page.getByRole('button',{name:'Preview PDF',exact:true}).click();await expect(page.getByTitle('PDF invitation preview')).toBeVisible();await page.getByRole('button',{name:'Close PDF preview',exact:true}).click();
  const denied=await request.get(`/api/v1/invitations/${invitationId}`,{headers:{Authorization:`Bearer ${authB.accessToken}`}});expect(denied.status()).toBe(404);
  const imageDownload=page.waitForEvent('download');await page.getByRole('button',{name:'Download PNG',exact:true}).click();expect((await imageDownload).suggestedFilename()).toMatch(/\.png$/);
  const pdfDownload=page.waitForEvent('download');await page.getByRole('button',{name:'Download PDF',exact:true}).click();expect((await pdfDownload).suggestedFilename()).toMatch(/\.pdf$/);

  await page.getByLabel('Message language',{exact:true}).selectOption('hi-Latn');
  await page.getByRole('button',{name:'Generate caption preview'}).click();
  await expect(page.getByLabel('Caption',{exact:true})).toHaveValue(/Arjun aur Riya/);
  const message='सादर आमंत्रण 💌\nSee you there!';
  await page.getByLabel('Caption',{exact:true}).fill(message);
  await page.getByLabel('Wedding hashtag (optional)',{exact:true}).fill('शुभविवाह');
  await page.getByRole('button',{name:'Save message'}).click();
  await expect(page.getByText('Message saved.',{exact:true})).toBeVisible();
  const shareText=message+'\n\n#शुभविवाह';
  const whatsapp=new URL((await page.getByRole('link',{name:'Open text in WhatsApp'}).getAttribute('href'))!);
  expect(whatsapp.origin).toBe('https://wa.me');
  expect(whatsapp.searchParams.get('text')).toBe(shareText);
  const schedule=page.getByRole('region',{name:'Ceremony schedule'});
  await expect(schedule.getByText('No ceremonies have been added.')).toBeVisible();
  await expect(schedule.getByText(/Test Palace/)).toBeVisible();
  await schedule.getByRole('button',{name:'Add ceremony',exact:true}).click();
  await schedule.getByLabel('Ceremony type').selectOption('RECEPTION');
  await schedule.getByLabel('Ceremony title').fill('Evening reception');
  await schedule.getByLabel('Ceremony date').fill('2099-02-16');
  await schedule.getByLabel('Start time').fill('18:30');
  await schedule.getByLabel('End time').fill('21:00');
  await schedule.getByRole('button',{name:'Save ceremony'}).click();
  await expect(schedule.getByRole('article',{name:'Evening reception'})).toContainText('18:30');
  page.once('dialog',dialog=>dialog.accept());
  await schedule.getByRole('button',{name:'Copy primary details'}).click();
  await expect(schedule.getByLabel('Ceremony date')).toHaveValue('2099-02-15');
  await expect(schedule.getByLabel('Venue name')).toHaveValue('Test Palace');
  await schedule.getByRole('button',{name:'Save ceremony'}).click();
  const primaryCopy=schedule.getByRole('article',{name:'Wedding',exact:true});
  await expect(primaryCopy).toBeVisible();
  await primaryCopy.getByRole('button',{name:'Move up'}).click();
  await expect(primaryCopy).toContainText('Position 1 of 2');
  const cinema=page.getByRole('region',{name:'Cinematic preview'});
  await expect(cinema).toHaveCount(0);
  await page.getByRole('link',{name:'Cinematic Studio'}).click();
  await expect(cinema.getByLabel('Cinematic template')).toHaveValue('ROYAL_PALACE_01/1');
  await cinema.getByLabel('Closing message (optional)').fill('See you at the palace');
  await cinema.getByRole('button',{name:'Generate storyboard'}).click();
  const opening=cinema.getByRole('img',{name:'Scene preview for You are invited'});
  await expect(opening).toBeVisible({timeout:15000});
  await expect.poll(()=>opening.evaluate((img:HTMLImageElement)=>img.naturalWidth)).toBe(576);
  await expect(cinema.getByRole('button',{name:'Preview Wedding',exact:true})).toBeVisible();
  await expect(cinema.getByRole('button',{name:'Preview Evening reception',exact:true}).locator('img'))
    .toBeVisible({timeout:15000});
  expect((await request.put(`/api/v1/invitations/${invitationId}/messages/en`,{
    headers:privateHeaders,data:{tone:'SIMPLE',caption:'A revised greeting',hashtag:'#AtThePalace'},
  })).status()).toBe(200);
  await cinema.getByRole('button',{name:'Next scenes'}).click();
  await expect(cinema.getByRole('alert')).toContainText('Your options are still here.');
  await cinema.getByRole('button',{name:'Reload storyboard'}).click();
  await expect(opening).toBeVisible({timeout:15000});
  await expect(cinema.getByLabel('Closing message (optional)')).toHaveValue('See you at the palace');
  await page.getByRole('link',{name:'Overview'}).click();
  await page.getByRole('link',{name:'Edit design'}).click();await page.getByLabel('Venue',{exact:true}).fill('Updated Palace');await page.getByRole('button',{name:'Save & regenerate'}).click();await expect(page).toHaveURL(new RegExp(`/invitations/${invitationId}$`));
  await expect(primaryCopy).toContainText('Position 1 of 2');
  await expect(schedule.getByText(/Updated Palace/)).toBeVisible();
  await page.getByRole('link',{name:'Guest list',exact:true}).click();await page.getByLabel('Guest name',{exact:true}).fill('Test Guest');await page.getByLabel('Invited seats',{exact:true}).fill('2');await page.getByRole('button',{name:'Add guest',exact:true}).click();
  const guestRow=page.getByRole('row').filter({hasText:'Test Guest'});await expect(guestRow).toBeVisible();
  await guestRow.getByRole('button',{name:'Edit',exact:true}).click();await page.getByLabel('Household (optional)').fill('Test family');await page.getByRole('button',{name:'Save guest',exact:true}).click();await expect(page.getByText('Guest updated.')).toBeVisible();
  await page.setViewportSize({width:360,height:800});expect(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth)).toBe(true);await expect(page.getByLabel('Guest name',{exact:true})).toBeVisible();await page.setViewportSize({width:1280,height:900});
  await page.getByLabel('CSV guest list').setInputFiles({name:'guests.csv',mimeType:'text/csv',buffer:Buffer.from('guestName,email,phoneNumber,householdName,invitedSeats\nCSV Guest,,,,1\n')});
  await page.getByRole('button',{name:'Import guests',exact:true}).click();await expect(page.getByText('Imported 1 guests.')).toBeVisible();
  await page.getByLabel('CSV guest list').setInputFiles({name:'bad.csv',mimeType:'text/csv',buffer:Buffer.from('guestName,email,phoneNumber,householdName,invitedSeats\nBad Guest,,,,99\n')});await page.getByRole('button',{name:'Import guests',exact:true}).click();await expect(page.getByRole('alert')).toContainText(/line|CSV/);
  const exportDownload=page.waitForEvent('download');await page.getByRole('button',{name:'Export current guest report'}).click();expect((await exportDownload).suggestedFilename()).toBe('invitation-guests.csv');
  await page.getByRole('link',{name:'RSVPs',exact:true}).click();await page.getByLabel('Accept responses').selectOption('yes');await page.getByRole('button',{name:'Apply all settings'}).click();await expect(page.getByText('RSVP settings applied.')).toBeVisible();
  await page.getByRole('link',{name:'Guest list',exact:true}).click();await page.getByRole('row').filter({hasText:'Test Guest'}).getByRole('button',{name:'Invite',exact:true}).click();
  const issuance=page.waitForResponse(r=>r.url().endsWith('/share-links')&&r.request().method()==='POST');await page.getByRole('button',{name:'Create personal link'}).click();
  const guestLink=await (await issuance).json() as {id:number;token:string};const guestUrl=await page.getByLabel('Shareable invitation link').inputValue();expect(new URL(guestUrl).pathname.startsWith('/g/')).toBe(true);
  const guestPage=await browser.newPage();await guestPage.setViewportSize({width:360,height:800});await guestPage.goto(guestUrl);await expect(guestPage.getByText('Dear Test Guest, you’re invited')).toBeVisible();expect(await guestPage.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth)).toBe(true);
  await guestPage.getByLabel('Number attending').fill('2');await guestPage.getByRole('button',{name:'Send response',exact:true}).click();await expect(guestPage.getByText('Thank you. Your response has been recorded.')).toBeVisible();
  await guestPage.getByRole('button',{name:'Update response',exact:true}).click();
  const guestSummary=await request.get(`/api/v1/invitations/${invitationId}/guests/summary`,{headers:privateHeaders});expect(await guestSummary.json()).toMatchObject({totalGuests:2,acceptedGuests:1,confirmedAttendees:2});
  await page.getByRole('button',{name:'Refresh guest list'}).click();await expect(page.getByRole('row').filter({hasText:'Test Guest'})).toContainText('ATTENDING');
  await guestPage.getByLabel('Will you join us?').selectOption('DECLINED');await guestPage.getByRole('button',{name:'Send response',exact:true}).click();await expect(guestPage.getByText('Thank you. Your response has been recorded.')).toBeVisible();
  await page.getByRole('link',{name:'Invitation',exact:true}).click();const genericIssuance=page.waitForResponse(r=>r.url().endsWith('/share-links')&&r.request().method()==='POST');await page.getByRole('button',{name:'Create share link',exact:true}).click();const generic=await (await genericIssuance).json() as {id:number;token:string};const genericUrl=await page.getByLabel('Shareable invitation link').inputValue();
  const publicPage=await browser.newPage();await publicPage.goto(genericUrl);await expect(publicPage.getByRole('heading',{name:/Riya/})).toBeVisible();await expect(publicPage.getByRole('region',{name:'Ceremony schedule'})).toHaveCount(0);await expect(publicPage.getByText('Evening reception')).toHaveCount(0);await publicPage.getByLabel('Your name').fill('Anonymous Test Guest');await publicPage.getByRole('button',{name:'Send response',exact:true}).click();await expect(publicPage.getByText('Thank you. Your response has been recorded.')).toBeVisible();await publicPage.getByRole('button',{name:'Response saved',exact:true}).click();
  expect(await (await request.get(`/api/v1/invitations/${invitationId}/rsvps/summary`,{headers:privateHeaders})).json()).toMatchObject({totalResponses:2});
  page.once('dialog',dialog=>dialog.accept());await page.getByRole('listitem').filter({hasText:`Link #${generic.id}`}).getByRole('button',{name:'Revoke',exact:true}).click();await expect(page.getByRole('listitem').filter({hasText:`Link #${generic.id}`})).toContainText('Revoked');
  await publicPage.reload();await expect(publicPage.getByRole('heading',{name:'This invitation is unavailable'})).toBeVisible();
  await page.getByRole('link',{name:'Guest list',exact:true}).click();await page.getByRole('row').filter({hasText:'Test Guest'}).getByRole('button',{name:'Invite',exact:true}).click();await page.getByLabel('Link ID to revoke').fill(String(guestLink.id));page.once('dialog',dialog=>dialog.accept());await page.getByRole('button',{name:'Revoke personal link',exact:true}).click();await expect(page.getByText('Personal link revoked.')).toBeVisible();await guestPage.reload();await expect(guestPage.getByRole('heading',{name:'This invitation is unavailable'})).toBeVisible();
  const otherPage=await browser.newPage();await otherPage.goto(new URL(`/invitations/${invitationId}`,page.url()).href);await signIn(otherPage,other);await expect(otherPage.getByRole('alert')).toContainText('unavailable or you do not have access');
  await otherPage.goto(new URL(`/invitations/${invitationId}/cinematic`,page.url()).href);
  await signIn(otherPage,other);
  await expect(otherPage.getByRole('alert')).toContainText('unavailable or you do not have access');
  await expect(otherPage.getByRole('navigation',{name:'Invitation sections'})).toHaveCount(0);
  await page.getByRole('button',{name:'Sign out',exact:true}).click();await expect(page).toHaveURL(/\/login$/);expect(await page.evaluate(()=>localStorage.length)).toBe(0);
  await guestPage.close();await publicPage.close();await otherPage.close();
});

test('keeps card language independent, persists Hindi UI, and checks desktop and mobile routes', async ({page,request}) => {
  const login=`hindi-e2e-${randomUUID()}@example.test`,password=randomUUID()+'Az9!';
  const phone='7'+String(Date.now());
  expect((await request.post('/api/v1/auth/register',{data:{login,password,displayName:'प्रिया Test',phoneNumber:phone}})).status()).toBe(201);
  const {accessToken}=await (await request.post('/api/v1/auth/login',{data:{login,password}})).json() as {accessToken:string};
  const headers={Authorization:`Bearer ${accessToken}`};
  async function signIn(emailLabel:string,passwordLabel:string,button:string){
    await page.getByLabel(emailLabel).fill(login);
    await page.getByLabel(passwordLabel,{exact:true}).fill(password);
    await page.getByRole('button',{name:button,exact:true}).click();
    await expect(page).toHaveURL(/\/(dashboard|invitations\/\d+)$/);
  }
  await page.goto('/login');
  await signIn('Email address','Password','Sign in');
  await page.getByRole('link',{name:/Create an invitation/}).click();
  await page.getByLabel('Bride’s name').fill('श्री प्रिया & Family');
  await page.getByLabel('Invitation language').selectOption('hi');
  await page.getByRole('button',{name:'Generate invitation'}).click();
  await expect(page.getByRole('alert')).toContainText('Complete this field');
  await page.getByLabel('App language').selectOption('hi');
  await expect(page.getByRole('alert')).toContainText('यह फ़ील्ड भरें');
  await expect(page.getByLabel('दुल्हन का नाम')).toHaveValue('श्री प्रिया & Family');
  await expect(page.getByLabel('निमंत्रण की भाषा')).toHaveValue('hi');
  await page.getByLabel('ऐप की भाषा').selectOption('en');

  async function generate(language:'en'|'hi',card:'en'|'hi'){
    const labels=language==='en'?
      ['Bride’s name','Groom’s name','Wedding date','Venue','Invitation design','Invitation language','Generate invitation']:
      ['दुल्हन का नाम','दूल्हे का नाम','विवाह तिथि','स्थान','निमंत्रण का डिज़ाइन','निमंत्रण की भाषा','निमंत्रण तैयार करें'];
    await page.getByLabel(labels[0],{exact:true}).fill('श्री प्रिया & Family');
    await page.getByLabel(labels[1],{exact:true}).fill('अर्जुन Kumar');
    await page.getByLabel(labels[2],{exact:true}).fill('2099-02-15');
    await page.getByLabel(labels[3],{exact:true}).fill('क्षेत्र <Hall>');
    await page.getByLabel(labels[4],{exact:true}).selectOption('ROYAL_GOLD');
    await page.getByLabel(labels[5],{exact:true}).selectOption(card);
    const submission=page.waitForRequest(req=>req.method()==='POST'&&req.url().endsWith('/api/v1/invitations'));
    await page.getByRole('button',{name:labels[6],exact:true}).click();
    expect((await submission).postDataJSON()).toMatchObject({language:card,venue:'क्षेत्र <Hall>'});
    await expect(page).toHaveURL(/\/invitations\/\d+$/,{timeout:45000});
    return new URL(page.url()).pathname.split('/').at(-1)!;
  }
  const hindi=await generate('en','hi');
  await page.getByLabel('App language').selectOption('hi');
  await page.reload();
  await expect(page.locator('html')).toHaveAttribute('lang','hi');
  await page.goto('/login');
  await signIn('ईमेल पता','पासवर्ड','साइन इन करें');
  await page.getByRole('link',{name:'डैशबोर्ड',exact:true}).click();
  await page.getByRole('link',{name:'निमंत्रण बनाएँ',exact:true}).click();
  await expect(page.getByRole('heading',{name:'निमंत्रण बनाएँ'})).toBeVisible();
  const english=await generate('hi','en');
  const schedule=page.getByRole('region',{name:'समारोहों का कार्यक्रम'});
  await schedule.getByRole('button',{name:'समारोह जोड़ें',exact:true}).click();
  await schedule.getByLabel('समारोह का प्रकार').selectOption('HALDI');
  await schedule.getByLabel('समारोह का शीर्षक').fill('परिवार की हल्दी 💌');
  await schedule.getByLabel('समारोह की तारीख').fill('2099-02-14');
  await schedule.getByRole('button',{name:'समारोह सहेजें'}).click();
  await expect(schedule.getByRole('article',{name:'परिवार की हल्दी 💌'})).toBeVisible();

  const cinema=page.getByRole('region',{name:'सिनेमाई पूर्वावलोकन'});
  await page.getByRole('link',{name:'सिनेमाई स्टूडियो'}).click();
  await cinema.getByLabel('दृश्यों की भाषा').selectOption('hi');
  await cinema.getByRole('button',{name:'स्टोरीबोर्ड बनाएँ'}).click();
  const hindiScene=cinema.getByRole('img',{name:'सादर आमंत्रण का दृश्य पूर्वावलोकन'});
  await expect(hindiScene).toBeVisible({timeout:15000});
  await expect.poll(()=>hindiScene.evaluate((img:HTMLImageElement)=>img.naturalHeight)).toBe(1024);
  await expect(cinema.getByRole('button',{name:'परिवार की हल्दी 💌 का पूर्वावलोकन'})).toBeVisible();
  await page.setViewportSize({width:360,height:850});
  expect(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth)).toBe(true);
  await page.setViewportSize({width:1280,height:850});
  for(const [id,language] of [[hindi,'hi'],[english,'en']]){
    expect((await (await request.get(`/api/v1/invitations/${id}`,{headers})).json()).language).toBe(language);
    for(const asset of ['image','pdf']){
      const url=`/api/v1/invitations/${id}/${asset}`;
      const en=await request.get(url,{headers:{...headers,'Accept-Language':'en'}});
      const hi=await request.get(url,{headers:{...headers,'Accept-Language':'hi'}});
      expect(en.ok()&&hi.ok()).toBe(true);
      expect((await en.body()).equals(await hi.body())).toBe(true);
    }
  }
  const share=await request.post(`/api/v1/invitations/${hindi}/share-links`,{headers,data:{}});
  expect(share.status()).toBe(201);
  const {token}=await share.json() as {token:string};
  const guest = await request.post(`/api/v1/invitations/${hindi}/guests`,{
    headers,data:{guestName:'परीक्षण अतिथि',invitedSeats:2},
  });
  expect(guest.status()).toBe(201);
  const {id:guestId}=await guest.json() as {id:number};
  const guestShare=await request.post(`/api/v1/invitations/${hindi}/guests/${guestId}/share-links`,{headers,data:{}});
  expect(guestShare.status()).toBe(201);
  const {token:guestToken}=await guestShare.json() as {token:string};
  const routes=[
    ['/','An invitation.','एक निमंत्रण।'],['/templates','A first impression to treasure','एक यादगार पहली झलक'],
    ['/templates/ROYAL_GOLD','Royal Gold','शाही सुनहरा विवाह'],['/dashboard','Welcome','स्वागत है'],
    ['/account','प्रिया Test','प्रिया Test'],['/invitations','Your invitations','आपके निमंत्रण'],
    ['/invitations/new','Create invitation','निमंत्रण बनाएँ'],
    [`/invitations/${hindi}`,'Share your celebration','अपना उत्सव साझा करें'],
    [`/invitations/${hindi}/edit`,'Refine your invitation','निमंत्रण में बदलाव करें'],
    [`/invitations/${hindi}/guests`,'Your guest list','आपके मेहमानों की सूची'],
    [`/invitations/${hindi}/rsvps`,'Responses & attendance','जवाब और उपस्थिति'],
    ['/login','Welcome back','फिर से स्वागत है'],['/register','Begin your story','अपनी कहानी शुरू करें'],
    ['/unavailable','This page isn’t available','यह पृष्ठ उपलब्ध नहीं है'],
  ];
  for(const language of ['hi','en'] as const){
    if(language==='en') await page.getByLabel('ऐप की भाषा',{exact:true}).selectOption('en');
    for(const [path,englishText,hindiText] of routes){
      await page.evaluate(next=>{history.pushState(null,'',next);window.dispatchEvent(new PopStateEvent('popstate'));},path);
      const heading=language==='hi'?hindiText:englishText;
      await expect(page.getByRole('heading').filter({hasText:heading}).first()).toBeVisible();
      for(const width of [1280,360]){
        await page.setViewportSize({width,height:850});
        expect(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth),`${language} ${heading} at ${width}px`).toBe(true);
        if(path==='/invitations/new') await page.screenshot({path:`test-results/create-${language}-${width}.png`,fullPage:true});
      }
    }
  }
  // Keep each public page mounted while switching languages. This exercises both locales
  // using one real metadata request per link within the shared loopback rate window.
  for (const [path,endpoint] of [
    [`/i/${token}`,`/api/v1/public/invitations/${token}`],
    [`/g/${guestToken}`,`/api/v1/public/guests/${guestToken}/invitation`],
  ]) {
    const response=page.waitForResponse(value=>new URL(value.url()).pathname===endpoint);
    await page.evaluate(next=>{history.pushState(null,'',next);window.dispatchEvent(new PopStateEvent('popstate'));},path);
    expect((await response).status()).toBe(200);
    await expect(page.getByRole('heading',{name:'Kindly reply'})).toBeVisible();
    await page.getByLabel('App language',{exact:true}).selectOption('hi');
    await expect(page.getByRole('heading',{name:'कृपया जवाब दें'})).toBeVisible();
    for (const width of [1280,360]) {
      await page.setViewportSize({width,height:850});
      expect(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth)).toBe(true);
    }
    await page.getByLabel('ऐप की भाषा',{exact:true}).selectOption('en');
    await expect(page.getByRole('heading',{name:'Kindly reply'})).toBeVisible();
  }
});

test('two owned invitations display and edit the same wedding schedule',async({page})=>{
  const {E2E_SHARED_FIRST,E2E_SHARED_SECOND,CEREMONY_TEST_LOGIN,CEREMONY_TEST_PASSWORD}=process.env;
  test.skip(!E2E_SHARED_FIRST || !E2E_SHARED_SECOND || !CEREMONY_TEST_LOGIN || !CEREMONY_TEST_PASSWORD,
    'Requires two invitations for the same wedding in the disposable backend fixture');
  await page.goto(`/invitations/${E2E_SHARED_FIRST}`);
  await page.getByLabel('Email address').fill(CEREMONY_TEST_LOGIN!);
  await page.getByLabel('Password',{exact:true}).fill(CEREMONY_TEST_PASSWORD!);
  await page.getByRole('button',{name:'Sign in',exact:true}).click();
  const region=page.getByRole('region',{name:'Ceremony schedule'});
  const reception=region.getByRole('article',{name:'Reception',exact:true});
  await expect(reception).toContainText('Position 1 of 2');
  await reception.getByRole('button',{name:'Edit ceremony'}).click();
  await region.getByLabel('Ceremony title').fill('Shared reception');
  await region.getByRole('button',{name:'Save ceremony'}).click();
  await expect(region.getByRole('article',{name:'Shared reception'})).toBeVisible();
  await page.evaluate(next=>{history.pushState(null,'',next);window.dispatchEvent(new PopStateEvent('popstate'));},
    `/invitations/${E2E_SHARED_SECOND}`);
  const sharedReception=region.getByRole('article',{name:'Shared reception'});
  await expect(sharedReception).toContainText('Position 1 of 2');
  await sharedReception.getByRole('button',{name:'Move down'}).click();
  await expect(sharedReception).toContainText('Position 2 of 2');
  await page.evaluate(next=>{history.pushState(null,'',next);window.dispatchEvent(new PopStateEvent('popstate'));},
    `/invitations/${E2E_SHARED_FIRST}`);
  await expect(sharedReception).toContainText('Position 2 of 2');
});

test('renders a private video across Studio navigation, reload and cancellation',async({page,request},testInfo)=>{
  const {E2E_VIDEO,E2E_SHARED_FIRST,CEREMONY_TEST_LOGIN,CEREMONY_TEST_PASSWORD}=process.env;
  test.skip(E2E_VIDEO!=='true' || !E2E_SHARED_FIRST || !CEREMONY_TEST_LOGIN || !CEREMONY_TEST_PASSWORD,
    'Requires the disposable backend worker and an owned invitation fixture');
  const invitation=E2E_SHARED_FIRST!;
  const base=`/api/v1/invitations/${invitation}/cinematic/videos`;
  const overviewPath=`/invitations/${invitation}`;
  const studioPath=overviewPath+'/cinematic';
  const login=async(hindi:boolean,destination:string)=>{
    await page.getByLabel(hindi?'ईमेल पता':'Email address').fill(CEREMONY_TEST_LOGIN!);
    await page.getByLabel(hindi?'पासवर्ड':'Password',{exact:true}).fill(CEREMONY_TEST_PASSWORD!);
    await page.getByRole('button',{name:hindi?'साइन इन करें':'Sign in',exact:true}).click();
    await expect(page).toHaveURL(new RegExp(destination+'$'));
  };
  await page.goto(overviewPath);
  await login(false,overviewPath);
  const sections=page.getByRole('navigation',{name:'Invitation sections'});
  const overview=sections.getByRole('link',{name:'Overview'});
  const studio=sections.getByRole('link',{name:'Cinematic Studio'});
  await expect(overview).toHaveAttribute('aria-current','page');
  await overview.focus();
  await page.keyboard.press('Tab');
  await expect(studio).toBeFocused();
  await page.keyboard.press('Enter');
  await expect(page).toHaveURL(new RegExp(studioPath+'$'));
  await expect(studio).toHaveAttribute('aria-current','page');
  await page.goBack();
  await expect(overview).toHaveAttribute('aria-current','page');
  await page.goForward();
  await expect(studio).toHaveAttribute('aria-current','page');
  const cinema=page.getByRole('region',{name:'Cinematic preview'});
  await cinema.getByLabel('Scene language').selectOption('en');
  await cinema.getByLabel('Closing message (optional)').fill('See you at the palace');
  await cinema.getByRole('button',{name:'Generate storyboard'}).click();
  const opening=cinema.getByRole('img',{name:'Scene preview for You are invited'});
  await expect(opening).toBeVisible();
  await expect.poll(()=>opening.evaluate((image:HTMLImageElement)=>image.naturalWidth)).toBe(576);
  await page.evaluate(()=>window.scrollTo(0,0));
  await page.screenshot({path:testInfo.outputPath('studio-desktop-en.png')});
  await page.setViewportSize({width:390,height:920});
  expect(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth)).toBe(true);
  await page.screenshot({path:testInfo.outputPath('studio-mobile-en.png'),fullPage:true});
  await page.setViewportSize({width:1280,height:900});
  await cinema.getByLabel('Scene language').selectOption('hi');
  await cinema.getByRole('button',{name:'Generate storyboard'}).click();
  await cinema.getByLabel('Background music').selectOption('PALACE_DUSK_V1');
  let submissions=0, historyReads=0;
  page.on('request',req=>{
    const url=new URL(req.url());
    if(url.pathname===base && req.method()==='POST') submissions++;
    if(url.pathname===base && req.method()==='GET') historyReads++;
  });
  const creation=page.waitForResponse(r=>r.url().endsWith(base)&&r.request().method()==='POST');
  await cinema.getByRole('button',{name:'Render video',exact:true}).click();
  const queued=await creation;
  expect(queued.status()).toBe(202);
  const id=(await queued.json() as {id:string}).id;
  const jobs=page.getByRole('list',{name:'Video jobs'});
  await expect(jobs.getByRole('progressbar')).toBeVisible();
  await overview.click();
  await expect(cinema).toHaveCount(0);
  const readsWhileAway=historyReads;
  await new Promise(resolve=>setTimeout(resolve,2300));
  expect(historyReads).toBe(readsWhileAway);
  const remount=page.waitForResponse(r=>new URL(r.url()).pathname===base&&r.request().method()==='GET');
  await studio.click();
  expect((await (await remount).json()).jobs.map((job:{id:string})=>job.id)).toContain(id);
  expect(submissions).toBe(1);
  await expect(cinema.getByLabel('Closing message (optional)')).toHaveValue('');
  await expect(cinema.getByRole('button',{name:'Render video',exact:true})).toHaveCount(0);
  await page.getByLabel('App language',{exact:true}).selectOption('hi');
  await page.reload();
  await login(true,studioPath);
  await expect(page.getByRole('link',{name:'सिनेमाई स्टूडियो'})).toHaveAttribute('aria-current','page');

  const localized=page.getByRole('list',{name:'वीडियो कार्य'});
  await expect(localized.getByRole('button',{name:'MP4 डाउनलोड करें'})).toBeVisible({timeout:135000});
  await localized.getByRole('button',{name:'चलाने के लिए वीडियो लोड करें'}).click();
  const video=page.locator('video.video-playback');
  await expect(video).toBeVisible();
  await expect.poll(()=>video.evaluate((element:HTMLVideoElement)=>element.videoWidth),{timeout:15000}).toBe(1080);
  expect(await video.evaluate((element:HTMLVideoElement)=>element.videoHeight)).toBe(1920);
  expect(await video.evaluate((element:HTMLVideoElement)=>element.duration)).toBeGreaterThan(18);
  await video.evaluate(async element=>{const media=element as HTMLVideoElement; media.muted=true; await media.play();});
  await expect.poll(()=>video.evaluate((element:HTMLVideoElement)=>element.currentTime)).toBeGreaterThan(0);
  await video.evaluate(element=>(element as HTMLVideoElement).pause());
  await page.setViewportSize({width:360,height:850});
  expect(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth)).toBe(true);
  const downloading=page.waitForEvent('download');
  await localized.getByRole('button',{name:'MP4 डाउनलोड करें'}).click();
  const download=await downloading;
  expect(download.suggestedFilename()).toBe('invitemagic-video.mp4');
  await download.saveAs(testInfo.outputPath('invitemagic-video.mp4'));

  const {accessToken}=await (await request.post('/api/v1/auth/login',{
    data:{login:CEREMONY_TEST_LOGIN,password:CEREMONY_TEST_PASSWORD},
  })).json() as {accessToken:string};
  const headers={Authorization:`Bearer ${accessToken}`};
  expect((await request.get(`${base}/${id}/content`,{headers:{Range:'bytes=0-9'}})).status()).toBe(401);
  const range=await request.get(`${base}/${id}/content`,{headers:{...headers,Range:'bytes=0-9'}});
  expect(range.status()).toBe(206);
  expect((await range.body()).length).toBe(10);
  expect((await request.head(`${base}/${id}/content`,{headers})).status()).toBe(200);

  const hindiStudio=page.getByRole('region',{name:'सिनेमाई पूर्वावलोकन'});
  await hindiStudio.getByLabel('दृश्यों की भाषा').selectOption('hi');
  await hindiStudio.getByRole('button',{name:'स्टोरीबोर्ड बनाएँ'}).click();
  const hindiOpening=hindiStudio.getByRole('img',{name:'सादर आमंत्रण का दृश्य पूर्वावलोकन'});
  await expect(hindiOpening).toBeVisible();
  await expect.poll(()=>hindiOpening.evaluate((image:HTMLImageElement)=>image.naturalWidth)).toBe(576);
  await page.evaluate(()=>window.scrollTo(0,0));
  await page.screenshot({path:testInfo.outputPath('studio-mobile-hi.png'),fullPage:true});
  await page.setViewportSize({width:1280,height:900});
  await page.screenshot({path:testInfo.outputPath('studio-desktop-hi.png')});
  await page.getByRole('button',{name:'वीडियो तैयार करें',exact:true}).click();
  await localized.getByRole('button',{name:'वीडियो रद्द करें'}).click();
  await expect(localized.getByText('रद्द',{exact:true})).toBeVisible({timeout:25000});
  if(process.env.E2E_SHARED_SECOND){
    await page.goto(`/invitations/${process.env.E2E_SHARED_SECOND}/cinematic`);
    await login(true,`/invitations/${process.env.E2E_SHARED_SECOND}/cinematic`);
    await expect(page.getByRole('list',{name:'वीडियो कार्य'}).getByRole('button',{name:'MP4 डाउनलोड करें'})).toHaveCount(0);
    await expect(page.locator('video')).toHaveCount(0);
  }
});
