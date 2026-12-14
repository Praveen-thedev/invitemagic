import assert from 'node:assert/strict';
import { crc32, deflateSync } from 'node:zlib';
import { createHmac, randomInt, randomUUID } from 'node:crypto';
import { writeFile } from 'node:fs/promises';
import { setTimeout } from 'node:timers/promises';

const base = process.env.E2E_BACKEND_URL;
assert.equal(base, 'http://127.0.0.1:18196');
assert.equal(process.env.E2E_BILLING_FAKE, 'true');
const evidence = process.argv[2];
const root = '/api/v1/studio/drafts';
const orders = '/api/v1/orders';

async function req(method, path, status, token, body, extra = {}) {
  const headers = { ...extra };
  if (token) headers.Authorization = 'Bearer ' + token;
  if (body && !(body instanceof Uint8Array)) {
    headers['Content-Type'] = 'application/json';
    body = JSON.stringify(body);
  }
  const response = await fetch(base + path, { method, headers, body, signal: AbortSignal.timeout(45000) });
  assert.equal(response.status, status, method + ' ' + path.replace(/\/guests\/[\w-]{43}/, '/guests/[redacted]') + (response.status !== status ? ' ' + (await response.text()).slice(0, 320) : ''));
  return response;
}
const json = async (...args) => (await req(...args)).json();
const key = () => ({ 'Idempotency-Key': randomUUID() });

async function actor() {
  const login = 'release-' + randomUUID() + '@example.test';
  const password = randomUUID() + 'Aa9!';
  await req('POST', '/api/v1/auth/register', 201, null, {
    login, password, displayName: 'Synthetic release household', phoneNumber: '63' + randomInt(1000000000, 9999999999)
  });
  const signIn = async () => (await json('POST', '/api/v1/auth/login', 200, null, { login, password })).accessToken;
  return { login, password, signIn, token: await signIn() };
}

async function startDraft(token) {
  return json('POST', root, 201, token);
}

const { token, signIn, login, password } = await actor();
const outsider = (await actor()).token;
const direct = { brideName: 'Legacy Bride', groomName: 'Legacy Groom', weddingDate: '2099-02-10',
  venue: 'Legacy Testing Garden', templateCode: 'ROYAL_GOLD', language: 'en' };
await req('POST', '/api/v1/invitations', 402, token, { ...direct, templateCode: 'FLORAL_ROMANCE_CARD' }, key());
const standard = await json('POST', '/api/v1/invitations', 201, token, direct, key());
await req('GET', '/api/v1/invitations/' + standard.invitationId + '/image', 200, token);
const first = await startDraft(token);
const separate = await startDraft(token);
const route = root + '/' + first.id;
const separateRoute = root + '/' + separate.id;
const details = { ...first.payload, format: 'BOTH', cardTemplate: 'FLORAL_ROMANCE_CARD',
  videoTemplate: 'FLORAL_ROMANCE_01', videoVersion: 1, bride: 'Anaya Sharma', groom: 'Kabir Dev',
  date: '2099-02-15', venue: 'Gulmohar Courtyard', city: 'Jaipur' };
const ready = await json('PUT', route, 200, token, { revision: 0, step: 'personalize', payload: details });
const upload = await json('POST', route + '/photos', 201, token,
  syntheticPortrait(),
  { ...key(), 'Content-Type': 'application/octet-stream', 'X-Photo-Consent': 'true' });
const photo = route + '/photos/' + upload.id;
await req('GET', photo, 401);
await req('GET', photo, 404, outsider);
await req('GET', photo, 200, token);
const saved = await json('PUT', route, 200, token, { revision: ready.revision, step: 'review',
  payload: { ...details, personalization: { version: 1, palette: 'ORIGINAL', font: 'LORA_ITALIC',
    monogram: 'AUTO', firstFamily: 'Private family line', photo: upload.id, crop: { x: 450, y: 360, zoom: 1130 } } } });
const { fingerprint } = await json('POST', route + '/preview', 200, token, { revision: saved.revision });
await req('GET', route + '/preview/card?fingerprint=' + fingerprint, 200, token);
const confirmation = { revision: saved.revision, fingerprint };
await req('POST', route + '/finalize', 402, token, confirmation, key());
const orderData = { ...confirmation, draft: first.id, packageVersion: 4 };
await req('POST', orders, 402, token, { ...orderData, packageCode: 'ESSENTIAL' }, key());
const checkout = await json('POST', orders, 200, token, { ...orderData, packageCode: 'ROYAL' }, key());
assert.equal(checkout.amount, 55555);
assert.equal(checkout.currency, 'INR');
const providerOrder = checkout.checkout.providerOrder;
const paymentId = providerOrder.replace('order_', 'pay_browser');
const secret = ['local', 'fixture', 'callback', 'key'].join('-');
const signature = createHmac('sha256', secret).update(providerOrder + '|' + paymentId).digest('hex');
const verified = await json('POST', orders + '/' + checkout.id + '/verify', 200, token, { paymentId, signature });
assert.equal(verified.state, 'PAID');
const event = JSON.stringify({event:'payment.captured',payload:{payment:{entity:{id:paymentId,order_id:providerOrder}}}});
const webhookSignature = createHmac('sha256', ['local','fixture','webhook','key'].join('-')).update(event).digest('hex');
const webhook = await fetch(base+'/api/v1/webhooks/razorpay',{method:'POST',headers:{'Content-Type':'application/json',
  'X-Razorpay-Event-Id':'evt_recovery_fixture','X-Razorpay-Signature':webhookSignature},body:event});
assert.equal(webhook.status,204);
const resumedToken = await signIn();
const access = await json('GET', route + '/entitlements', 200, resumedToken);
for (const capability of ['CARD', 'VIDEO', 'PREMIUM_TEMPLATE', 'PERSONALIZATION', 'WEBSITE']) {
  assert.ok(access.capabilities.includes(capability), capability);
}
assert.deepEqual(await json('GET', separateRoute + '/entitlements', 200, token), { required: true, capabilities: [] });
await req('GET', route + '/entitlements', 404, outsider);
const independent = await json('PUT', separateRoute, 200, token, { revision: 0, step: 'review', payload: {
  ...separate.payload, cardTemplate: 'ROYAL_GOLD', bride: 'Synthetic Bride', groom: 'Synthetic Groom',
  date: '2099-02-15', venue: 'Garden'
} });
const secondPreview = await json('POST', separateRoute + '/preview', 200, token, { revision: independent.revision });
await req('POST', separateRoute + '/finalize', 402, token,
  { revision: independent.revision, fingerprint: secondPreview.fingerprint }, key());

const finalizeKey = key();
const submitted = await json('POST', route + '/finalize', 202, resumedToken, confirmation, finalizeKey);
assert.equal(submitted.status, 'SUBMITTED');
assert.ok(submitted.invitationId && submitted.videoJobId);
const replay = await json('POST', route + '/finalize', 202, token, confirmation, finalizeKey);
assert.equal(replay.invitationId, submitted.invitationId);
assert.equal(replay.videoJobId, submitted.videoJobId);
const invitation = '/api/v1/invitations/' + submitted.invitationId;
const film = invitation + '/cinematic/videos/' + submitted.videoJobId;
const media = {};
for (const [file, path, magic] of [['royal.png', invitation + '/image', 'PNG'], ['royal.pdf', invitation + '/pdf', '%PDF']]) {
  const response = await req('GET', path, 200, token);
  const bytes = Buffer.from(await response.arrayBuffer());
  assert.ok(bytes.subarray(0, 8).toString('ascii').includes(magic));
  media[file] = bytes.length;
  await writeFile(evidence + '/' + file, bytes);
}
await req('GET', invitation + '/image', 404, outsider);
let job;
const deadline = Date.now() + 240000;
while (Date.now() < deadline) {
  job = await json('GET', film, 200, token);
  if (job.status === 'COMPLETED') break;
  assert.ok(!['FAILED', 'CANCELLED'].includes(job.status));
  await setTimeout(1700);
}
assert.equal(job?.status, 'COMPLETED');
const buffer = Buffer.from(await (await req('GET', film + '/download', 200, token)).arrayBuffer());
assert.equal(buffer.subarray(4, 8).toString('ascii'), 'ftyp');
media['royal.mp4'] = buffer.length;
await writeFile(evidence + '/royal.mp4', buffer);
await req('DELETE', photo, 409, token);

await req('PATCH', invitation + '/rsvp-settings', 200, token, { enabled: true, maxPartySize: 2 });
const guest = await json('POST', invitation + '/guests', 201, token, {
  guestName: 'Synthetic Guest', email: 'synthetic-guest@example.test', invitedSeats: 2
});
const link = await json('POST', invitation + '/guests/' + guest.id + '/share-links', 201, token);
const site = invitation + '/microsite';
const slug = 'release-royal-' + randomUUID().slice(0, 8);
const publicSite = '/api/v1/public/weddings/' + slug;
const siteDraft = { slug, theme: 'FLORAL_ROMANCE', locale: 'en', names: true, date: true,
  venue: false, ceremonies: [], ceremonyVenues: false, ceremonyDirections: false, card: true,
  videoJob: submitted.videoJobId, rsvp: true };
await req('PUT', site, 200, token, { version: 0, draft: siteDraft });
await req('GET', publicSite, 404);
const privatePreview = await json('POST', site + '/preview', 200, token);
let publication = await json('POST', site + '/publish', 200, token,
  { version: 1, fingerprint: privatePreview.fingerprint }, key());
const published = await json('GET', publicSite, 200);
assert.equal(published.revision, publication.revision);
assert.equal(published.content.rsvp, true);
assert.equal(published.content.card, true);
assert.equal(published.content.video, true);
for (const value of [upload.id, 'Private family line', 'synthetic-guest@example.test', 'Gulmohar Courtyard']) {
  assert.ok(!JSON.stringify(published).includes(value));
}
const publicFilm = publicSite + '/assets/video?revision=' + publication.revision;
await req('GET', publicFilm, 206, null, null, { Range: 'bytes=0-31' });
await req('GET', publicSite + '/assets/png?revision=' + publication.revision, 200);
await req('GET', photo, 401);
await req('GET', publicSite + '/guest', 200, null, null, { 'X-Wedding-Guest': link.token });
await req('POST', '/api/v1/public/guests/' + link.token + '/rsvp', 200, null, {
  response: 'ATTENDING', attendeeCount: 2
});
assert.equal((await json('GET', invitation + '/rsvps/summary', 200, token)).confirmedAttendees, 2);
const revokedRevision=publication.revision;
await req('POST',site+'/unpublish',200,token,{version:2});
await req('GET',publicSite,404);
const secondPublication=await json('POST',site+'/preview',200,token);
publication=await json('POST',site+'/publish',200,token,{version:3,fingerprint:secondPublication.fingerprint},key());
await req('GET',publicSite+'/assets/png?revision='+revokedRevision,404);
const pending = await json('POST', orders, 200, token, {draft: separate.id, revision: independent.revision,
  fingerprint: secondPreview.fingerprint, packageVersion: 4, packageCode: 'ESSENTIAL'}, key());
assert.notEqual(pending.state, 'PAID');
const recoveredJobs = [];
for (const locale of ['hi','en']) {
  const options={templateCode:'FLORAL_ROMANCE_01',templateVersion:1,locale,includeHashtag:false,ceremonyIds:[]};
  const {snapshotFingerprint}=await json('POST',invitation+'/cinematic/storyboard',200,token,options);
  const request={options,snapshotFingerprint,musicCode:null};
  const retry=key();
  const job=await json('POST',invitation+'/cinematic/videos',202,token,request,retry);
  recoveredJobs.push({id:job.id,request,retry});
}
const firstJob=invitation+'/cinematic/videos/'+recoveredJobs[0].id;
for(let attempt=0;attempt<15;attempt++){
  const job=await json('GET',firstJob,200,token);
  if(job.status==='RUNNING')break;
  assert.equal(job.status,'QUEUED');
  await setTimeout(300);
}
assert.equal((await json('GET',firstJob,200,token)).status,'RUNNING');
assert.equal((await json('GET',invitation+'/cinematic/videos/'+recoveredJobs[1].id,200,token)).status,'QUEUED');
await writeFile(evidence+'/synthetic-state.json', JSON.stringify({login,password,photo,route,confirmation,
  finalizeKey,first, checkout, pending, separateRoute, submitted, invitation, film, publicSite,
  revision: publication.revision, revokedRevision, standardId:standard.invitationId, link, media, recoveredJobs}, null, 2));
console.log('PASS paid personalized card, real video, active public website, RSVP, pending order, running lease and queued video seeded');

function syntheticPortrait() {
  const chunk=(name,data)=>{
    const result=Buffer.alloc(data.length+12);
    result.writeUInt32BE(data.length);
    result.write(name,4,4,'ascii');
    data.copy(result,8);
    result.writeUInt32BE(crc32(result.subarray(4,-4)),result.length-4);
    return result;
  };
  const header=Buffer.alloc(13);
  header.writeUInt32BE(64,0);header.writeUInt32BE(64,4);header[8]=8;header[9]=2;
  const rows=Buffer.alloc((1+64*3)*64);
  for(let y=0;y<64;y++)for(let x=0;x<64;x++){
    const offset=y*(1+64*3)+1+x*3;
    rows[offset]=x*4;rows[offset+1]=y*4;rows[offset+2]=150;
  }
  return Buffer.concat([Buffer.from([137,80,78,71,13,10,26,10]),chunk('IHDR',header),
    chunk('IDAT',deflateSync(rows)),chunk('IEND',Buffer.alloc(0))]);
}
