const assert=require('node:assert/strict');
const fs=require('node:fs/promises');
const {randomUUID}=require('node:crypto');
const origin=process.env.CEREMONY_TEST_ORIGIN;
assert.match(origin || '',/^http:\/\/127\.0\.0\.1:[1-9]\d*$/,'Requires a local disposable backend');
const [mode,file]=process.argv.slice(2);
let access;

async function request(path,method='GET',data,expected=200,extra={}) {
  const headers={...extra};
  if(access) headers.Authorization='Bearer '+access;
  if(data) headers['Content-Type']='application/json';
  const response=await fetch(origin+path,{method,headers,body:data&&JSON.stringify(data)});
  assert.equal(response.status,expected,`${method} response status`);
  return response;
}

async function jobUntil(path,accept,ms) {
  const until=Date.now()+ms;
  let last;
  while(Date.now()<until) {
    last=await (await request(path)).json();
    if(accept(last)) return last;
    assert.ok(!['FAILED','CANCELLED'].includes(last.status),`Job failed in phase ${last.phase}: ${last.failureCode}`);
    await new Promise(resolve=>setTimeout(resolve,350));
  }
  assert.fail(`Job timed out in phase ${last?.phase}, attempts ${last?.attempts}`);
}

async function main() {
  const registered=await (await request('/api/v1/auth/login','POST',{
    login:process.env.CEREMONY_TEST_LOGIN,password:process.env.CEREMONY_TEST_PASSWORD,
  })).json();
  access=registered.accessToken;
  if(mode==='enqueue') {
    const invitation=await (await request('/api/v1/invitations','POST',{
      brideName:'अनाया',groomName:'Kabir',weddingDate:'2099-02-15',venue:'Synthetic palace',city:'Jaipur',
      templateCode:'ROYAL_GOLD',language:'hi',
    },201,{'Idempotency-Key':randomUUID()})).json();
    const root='/api/v1/invitations/'+invitation.invitationId;
    const options={templateCode:'ROYAL_PALACE_01',templateVersion:1,locale:'hi',includeHashtag:true,hashtagOverride:'#शुभविवाह'};
    const story=await (await request(root+'/cinematic/storyboard','POST',options)).json();
    const body={options,snapshotFingerprint:story.snapshotFingerprint,musicCode:null};
    const key=randomUUID();
    const base=root+'/cinematic/videos';
    const queued=await (await request(base,'POST',body,202,{'Idempotency-Key':key})).json();
    await jobUntil(base+'/'+queued.id,job=>job.phase==='ENCODING',45000);
    await fs.writeFile(file,JSON.stringify({root,path:base+'/'+queued.id,key,body}));
    console.log('PASS first worker reached encoding before the application was stopped');
    return;
  }
  assert.equal(mode,'recover');
  const {root,path,key,body}=JSON.parse(await fs.readFile(file,'utf8'));
  await request(root,'PATCH',{brideName:'Synthetic changed'},200);
  const returned=await (await request(root+'/cinematic/videos','POST',body,202,{'Idempotency-Key':key})).json();
  assert.ok(path.endsWith('/'+returned.id));
  await request(root+'/cinematic/videos','POST',body,409,{'Idempotency-Key':randomUUID()});
  const job=await jobUntil(path,item=>item.status==='COMPLETED',140000);
  assert.equal(job.attempts,2);
  assert.equal(job.video.width,1080);
  assert.equal(job.video.height,1920);
  const range=await request(path+'/content','GET',undefined,206,{Range:'bytes=0-11'});
  assert.equal((await range.arrayBuffer()).byteLength,12);
  console.log('PASS restarted worker reclaimed the expired lease, rendered the accepted snapshot and served a private byte range');
}
main().catch(error=>{console.error(error.message);process.exitCode=1;});
