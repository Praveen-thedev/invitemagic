const assert = require('node:assert/strict');
const {createHash,randomUUID} = require('node:crypto');
const {readFileSync,writeFileSync} = require('node:fs');

const {CEREMONY_TEST_ORIGIN: origin,CEREMONY_TEST_LOGIN: login,CEREMONY_TEST_PASSWORD: password} = process.env;
assert.match(origin ?? '',/^http:\/\/127\.0\.0\.1:[0-9]+$/);
assert.match(login ?? '',/^[^@]+@example\.test$/);
assert.ok(password,'Supply the synthetic fixture password');
const caption = 'शुभ विवाह 💌\nSee you there!';
const hashtag = '#शुभविवाह';
let accessToken;

async function request(path,{method='GET',data,expected=200,headers={}}={}) {
  const response = await fetch(origin+path,{
    method,
    headers:{
      ...(accessToken ? {Authorization:'Bearer '+accessToken} : {}),
      ...(data ? {'Content-Type':'application/json'} : {}),
      ...headers,
    },
    body:data ? JSON.stringify(data) : undefined,
  });
  assert.equal(response.status,expected,`${method} ${path.startsWith('/api/v1/public/') ? 'public share' : path}`);
  return response;
}

async function signIn() {
  const response = await request('/api/v1/auth/login',{method:'POST',data:{login,password}});
  accessToken = (await response.json()).accessToken;
}

async function assetHashes(path) {
  return Promise.all(['image','pdf'].map(async kind=>{
    const response = await request(path+'/'+kind);
    return createHash('sha256').update(Buffer.from(await response.arrayBuffer())).digest('hex');
  }));
}

async function add(path,scheduleVersion,ceremonyType,title,ceremonyDate) {
  return (await request(path+'/ceremonies',{method:'POST',expected:201,
    data:{scheduleVersion,ceremonyType,title,ceremonyDate,startTime:'17:30',endTime:'18:45'}})).json();
}

async function publicCard(shareUrl,primary) {
  const publicPath = new URL(shareUrl,origin).pathname;
  const response = await fetch(origin+publicPath);
  assert.equal(response.status,200,'existing generic share');
  const card = await response.json();
  assert.equal(card.weddingDate,primary.date);
  assert.equal(card.venue,primary.venue);
  assert.equal(card.city,primary.city);
  assert.equal('ceremonies' in card,false);
  assert.equal('scheduleVersion' in card,false);
}

async function save(stateFile) {
  await request('/api/v1/auth/register',{method:'POST',expected:201,
    data:{login,password,displayName:'Ceremony acceptance',phoneNumber:'8'+Date.now()}});
  await signIn();
  const created = await request('/api/v1/invitations',{method:'POST',expected:201,headers:{'Idempotency-Key':randomUUID()},
    data:{brideName:'प्रिया',groomName:'Rahul',weddingDate:'2099-02-15',venue:'क्षेत्र Hall',city:'Delhi',templateCode:'ROYAL_GOLD'}});
  const {invitationId} = await created.json();
  const path = '/api/v1/invitations/'+invitationId;
  const hashes = await assetHashes(path);
  const saved = await (await request(path+'/messages/hi-Latn',{method:'PUT',data:{tone:'SIMPLE',caption,hashtag}})).json();
  const {shareUrl} = await (await request(path+'/share-links',{method:'POST',expected:201,data:{}})).json();
  const empty = await (await request(path+'/ceremonies')).json();
  assert.equal(empty.scheduleVersion,0);
  assert.deepEqual(empty.ceremonies,[]);
  const first = await add(path,0,'HALDI','हल्दी 💌','2099-02-14');
  const second = await add(path,1,'RECEPTION','Reception','2099-02-16');
  const schedule = await (await request(path+'/ceremonies/order',{method:'PUT',
    data:{scheduleVersion:2,ceremonyIds:[second.ceremonies[1].id,first.ceremonies[0].id]}})).json();
  assert.equal(schedule.scheduleVersion,3);
  assert.deepEqual(schedule.ceremonies.map(row=>row.title),['Reception','हल्दी 💌']);
  assert.deepEqual(schedule.primary,empty.primary);
  assert.deepEqual(await (await request(path+'/messages/hi-Latn')).json(),saved);
  assert.deepEqual(await assetHashes(path),hashes);
  await publicCard(shareUrl,schedule.primary);
  writeFileSync(stateFile,JSON.stringify({invitationId,hashes,saved,shareUrl,schedule}),{flag:'wx'});
  console.log('PASS ceremony writes preserved the primary details, saved text, share and PNG/PDF hashes');
}

async function retrieve(stateFile) {
  const {invitationId,hashes,saved,shareUrl,schedule} = JSON.parse(readFileSync(stateFile,'utf8'));
  await signIn();
  const path = '/api/v1/invitations/'+invitationId;
  assert.deepEqual(await (await request(path+'/ceremonies')).json(),schedule);
  assert.deepEqual(await (await request(path+'/messages/hi-Latn')).json(),saved);
  assert.deepEqual(await assetHashes(path),hashes);
  await publicCard(shareUrl,schedule.primary);
  console.log('PASS restarted Spring retrieved the same schedule, row versions, primary data, text, share and PNG/PDF hashes');
}

async function readWithPreviousRelease(stateFile) {
  const {invitationId,hashes,saved,shareUrl,schedule} = JSON.parse(readFileSync(stateFile,'utf8'));
  await signIn();
  const path = '/api/v1/invitations/'+invitationId;
  assert.equal((await (await request(path)).json()).id,invitationId);
  assert.deepEqual(await (await request(path+'/messages/hi-Latn')).json(),saved);
  assert.deepEqual(await assetHashes(path),hashes);
  await publicCard(shareUrl,schedule.primary);
  console.log('PASS the previous release reads cards, messages and shares from the additive schema');
}

const [phase,stateFile] = process.argv.slice(2);
assert.ok(stateFile,'Supply a disposable state file');
const actions = new Map([['save',save],['retrieve',retrieve],['previous-release',readWithPreviousRelease]]);
const action = actions.get(phase);
assert.ok(action,'Specify save, retrieve or previous-release');
action(stateFile).catch(error=>{
  console.error(error.code === 'ERR_ASSERTION' ? 'Fixture check failed: '+String(error.message).split('\n')[0] : error.name);
  process.exitCode=1;
});
