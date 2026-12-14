import assert from 'node:assert/strict';
import { readFile, writeFile } from 'node:fs/promises';
import { randomUUID } from 'node:crypto';
import { setTimeout } from 'node:timers/promises';

const base = 'http://127.0.0.1:18198';
const source = process.argv[2];
const state = JSON.parse(await readFile(source + '/synthetic-state.json', 'utf8'));
async function request(route, status, options = {}) {
  const response = await fetch(base + route, { ...options, signal: AbortSignal.timeout(15000) });
  assert.equal(response.status, status, options.method + ' ' + route.split('?')[0]);
  return response;
}
const post = (data, headers = {}) => ({
  method:'POST', headers:{'Content-Type':'application/json', ...headers}, body:JSON.stringify(data),
});
const logged = await request('/api/v1/auth/login', 200, post({ login: state.login, password: state.password }));
const owner = { Authorization: 'Bearer ' + (await logged.json()).accessToken };
const access = await (await request(state.route + '/entitlements', 200, {headers:owner})).json();
assert.deepEqual(new Set(access.capabilities), new Set(['CARD','PREMIUM_TEMPLATE','VIDEO','PERSONALIZATION','WEBSITE','RSVP']));
const draft = await (await request(state.route, 200, {headers:owner})).json();
assert.equal(draft.invitationId, state.submitted.invitationId);
assert.equal(draft.videoJobId, state.submitted.videoJobId);
assert.equal(draft.payload.personalization.photo, state.photo.split('/').at(-1));
assert.equal(draft.revision, state.confirmation.revision);
await request(state.photo, 401);
assert.match((await request(state.photo, 200,{headers:owner})).headers.get('content-type'), /image\/jpeg/);

const checkout = await (await request('/api/v1/packages', 200)).json();
assert.equal(checkout.checkoutAvailable, false);
const paid = await (await request('/api/v1/orders/' + state.checkout.id, 200, {headers:owner})).json();
assert.equal(paid.order.state, 'PAID');
assert.equal(paid.order.amount, 55555);
assert.equal(paid.attempts.length, 1);
const pending = await (await request('/api/v1/orders/' + state.pending.id, 200, {headers:owner})).json();
assert.equal(pending.order.state, state.pending.state);
assert.equal(pending.order.checkout, null);
const replay = await (await request(state.route + '/finalize', 202,
  post(state.confirmation, { ...owner, ...state.finalizeKey }))).json();
assert.equal(replay.invitationId, draft.invitationId);
assert.equal(replay.videoJobId, draft.videoJobId);
const orderHistory = await (await request('/api/v1/orders', 200, {headers:owner})).json();
assert.equal(orderHistory.orders.length, 2);

// An eligible new project must still require payment during the pause.
const fresh = await (await request('/api/v1/studio/drafts', 201, post({}, owner))).json();
const freshRoute = '/api/v1/studio/drafts/' + fresh.id;
const payload = { ...fresh.payload, format:'CARD', cardTemplate:'ROYAL_GOLD',
  bride:'Sample', groom:'Partner', date:'2099-05-10', venue:'Test Garden' };
const saved = await (await request(freshRoute, 200, {
  ...post({revision:fresh.revision, step:'review', payload}, owner), method:'PUT',
})).json();
const review = await (await request(freshRoute + '/preview', 200, post({revision:saved.revision}, owner))).json();
const submission = {revision:saved.revision, fingerprint:review.fingerprint};
await request('/api/v1/orders', 503, post({
  ...submission, draft:fresh.id, packageCode:'ESSENTIAL', packageVersion:4,
}, {...owner, 'Idempotency-Key':randomUUID()}));
await request(freshRoute + '/finalize', 402, post(submission, {...owner, 'Idempotency-Key':randomUUID()}));
assert.equal((await (await request(freshRoute + '/order', 200, {headers:owner})).json()).order, null);
console.log('PASS paused checkout rejected new purchase and unpaid generation without reserving an order');

for (const [name, route] of [['royal.png',state.invitation+'/image'],['royal.pdf',state.invitation+'/pdf'],
    ['royal.mp4',state.film+'/download']]) {
  const result = await request(route, 200,{headers:owner});
  const data = Buffer.from(await result.arrayBuffer());
  assert.deepEqual(data, await readFile(source+'/'+name));
  await writeFile(process.argv[3]+'/'+name, data);
}
const site = await (await request(state.publicSite, 200)).json();
assert.equal(site.revision,state.revision);
assert.equal(site.content.rsvp,true);
assert.ok(!JSON.stringify(site).includes(draft.payload.personalization.photo));
await request(state.publicSite+'/assets/video?revision='+state.revision,206,{headers:{Range:'bytes=0-31'}});
if(state.revokedRevision)await request(state.publicSite+'/assets/png?revision='+state.revokedRevision,404);
if(state.standardId)await request('/api/v1/invitations/'+state.standardId+'/image',200,{headers:owner});
await request(state.publicSite+'/guest',200,{headers:{'X-Wedding-Guest':state.link.token}});
const rsvp = await (await request(state.invitation+'/rsvps/summary',200,{headers:owner})).json();
assert.equal(rsvp.confirmedAttendees,2);

if (state.recoveredJobs?.length) {
  const jobs = state.invitation+'/cinematic/videos';
  const deadline=Date.now()+240000;
  for (const saved of state.recoveredJobs) {
    let status;
    while(Date.now()<deadline){
      status=(await (await request(jobs+'/'+saved.id,200,{headers:owner})).json()).status;
      if(status==='COMPLETED')break;
      assert.ok(!['FAILED','CANCELLED'].includes(status));
      await setTimeout(1200);
    }
    assert.equal(status,'COMPLETED');
    const retry=await (await request(jobs,202,post(saved.request,{...owner,...saved.retry}))).json();
    assert.equal(retry.id,saved.id);
  }
  const rows=(await (await request(jobs,200,{headers:owner})).json()).jobs;
  assert.equal(rows.length,3);
  console.log('PASS interrupted lease and queued job published once, with the original job IDs');
}

const outsider = { login:randomUUID()+'@example.test', password:randomUUID()+'Aa9!' };
await request('/api/v1/auth/register',201,post({ ...outsider, displayName:'Restore test stranger', phoneNumber:'68'+Date.now() }));
const caller = await (await request('/api/v1/auth/login',200,post(outsider))).json();
const headers = { Authorization:'Bearer '+caller.accessToken };
for (const route of [state.photo,state.invitation+'/image','/api/v1/orders/'+state.checkout.id]) {
  await request(route,404,{headers});
}
console.log('PASS restored login, draft, private portrait, paid and pending orders, grants, idempotent generation, exact media, microsite, RSVP and owner isolation');
