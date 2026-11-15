// Real-browser smoke tests with isolated API fixtures; no production accounts or data.
const http = require('node:http');
const fs = require('node:fs');
const {spawn} = require('node:child_process');
const path = require('node:path');
const assert = require('node:assert/strict');
const root = path.resolve('src/main/resources/static');
const server = http.createServer((req,res) => {
  if(req.url.startsWith('/api/v1/')) {
    res.setHeader('Content-Type','application/json');
    if(req.url==='/api/v1/templates') return res.end(JSON.stringify([{templateCode:'royal-gold',templateName:'Royal Gold',category:'Wedding'}]));
    if(req.url.includes('/preview')) {res.setHeader('Content-Type','image/svg+xml');return res.end('<svg xmlns="http://www.w3.org/2000/svg" width="300" height="400"><rect width="300" height="400" fill="#e6d6a5"/></svg>');}
    if(req.url.endsWith('/auth/login')) return res.end(JSON.stringify({accessToken:'fixture'}));
    if(req.url.endsWith('/guests/summary')) return res.end(JSON.stringify({totalGuests:1,pendingGuests:1,acceptedGuests:0,confirmedAttendees:0}));
    if(req.url.includes('/guests')) return res.end(JSON.stringify(req.method==='POST'?{id:1}:{content:[{guestName:'Test Guest',status:'PENDING',invitedSeats:2}],last:true}));
    if(req.url.includes('/invitations')) return res.end(JSON.stringify(req.method==='POST'?{invitationId:1}:{content:[{id:1,templateName:'Royal Gold',status:'CREATED'}],last:true}));
    res.statusCode=404;return res.end('{}');
  }
  const file=path.join(root,req.url==='/'?'index.html':req.url.split('?')[0]);
  res.setHeader('Content-Type',file.endsWith('.js')?'text/javascript':file.endsWith('.css')?'text/css':'text/html');
  try{res.end(fs.readFileSync(file));}catch{res.statusCode=404;res.end();}
});
(async()=>{
 await new Promise(r=>server.listen(0,'127.0.0.1',r));
 const base=`http://127.0.0.1:${server.address().port}`;
 const profile=path.resolve('target/frontend-browser-test');
 const edge=spawn('C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',['--headless','--disable-gpu','--no-first-run','--remote-debugging-port=9335',`--user-data-dir=${profile}`,'about:blank'],{stdio:'ignore',windowsHide:true});
 let ws;
 try {
  let pages;
  for(let i=0;i<100;i++){try{pages=await(await fetch('http://127.0.0.1:9335/json')).json();if(pages.length)break;}catch{}await new Promise(r=>setTimeout(r,100));}
  ws=new WebSocket(pages[0].webSocketDebuggerUrl);await new Promise(r=>ws.addEventListener('open',r,{once:true}));
  let seq=0;const pending=new Map();ws.addEventListener('message',e=>{const m=JSON.parse(e.data);if(m.id){pending.get(m.id)?.(m);pending.delete(m.id);}});
  const send=(method,params={})=>new Promise(r=>{const id=++seq;pending.set(id,r);ws.send(JSON.stringify({id,method,params}));});
  const evaluate=async expression=>(await send('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true})).result.result.value;
  const wait=async expression=>{for(let i=0;i<100;i++){if(await evaluate(expression))return;await new Promise(r=>setTimeout(r,50));}throw Error('Timeout: '+expression+' BODY: '+await evaluate('document.body.innerText'));};
  await send('Page.navigate',{url:base});await wait('document.querySelector("#search")');
  assert(await evaluate('document.body.innerText.includes("Royal Gold")'));
  await evaluate('document.querySelector("#search").value="missing";document.querySelector("#search").dispatchEvent(new Event("input"))');
  assert(await evaluate('document.body.innerText.includes("No templates found")'));
  await evaluate('location.hash="#preview/royal-gold"');await wait('document.querySelector("#choose")');
  await evaluate('document.querySelector("#choose").click()');await wait('document.querySelector("input[type=email]")');
  await evaluate('document.querySelector("input[type=email]").value="test@example.com";document.querySelector("input[type=password]").value="password";document.querySelector("form").requestSubmit()');
  await wait('location.hash.startsWith("#create/")');
  if(process.argv.includes('--full')) {
    await wait('document.querySelector("input[name=brideName]")');
    await evaluate('for(const [k,v] of Object.entries({brideName:"A",groomName:"B",weddingDate:"2027-12-01",venue:"Garden"}))document.querySelector(`[name=${k}]`).value=v;document.querySelector("form").requestSubmit()');
    await wait('document.querySelector("#guest-form")');
    assert(await evaluate('document.body.innerText.includes("Test Guest")'));
    await evaluate('document.querySelector("[name=guestName]").value="New Guest";document.querySelector("#guest-form").requestSubmit()');
    await wait('document.querySelector("#guest-message").textContent.includes("Guest added")');
  }
  await send('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:true});
  assert(await evaluate('document.documentElement.scrollWidth <= innerWidth'));
  console.log('PASS: catalog, search empty state, preview, login, template continuation, mobile width'+(process.argv.includes('--full')?', creator, guest list and add':''));
 }finally{ws?.close();edge.kill();server.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});

