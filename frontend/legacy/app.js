'use strict';
const app = document.querySelector('#app');
let token = null, templates = [], generation = 0, pendingTemplate = null;
const esc = value => String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const previewUrl = code => `/api/v1/templates/${encodeURIComponent(code)}/preview`;
async function api(path, options = {}) {
  const headers = {...(options.body ? {'Content-Type':'application/json'} : {}), ...(token ? {Authorization:`Bearer ${token}`} : {})};
  const response = await fetch(`/api/v1${path}`, {...options, headers});
  if (!response.ok) {
    if (response.status === 401 && token) { token = null; location.hash = '#login'; }
    let message = `Request failed (${response.status}). Please try again.`;
    try { const body = await response.json(); message = body.message || body.detail || body.error || message; } catch {}
    throw new Error(message);
  }
  return response.status === 204 ? null : response.json();
}
function account() {
  document.querySelector('#account').innerHTML = token ? '<a href="#invitations">My invitations</a> <button class="secondary" id="logout">Sign out</button>' : '<a href="#login">Sign in</a>';
  document.querySelector('#logout')?.addEventListener('click', () => {token = null; pendingTemplate = null; location.hash = '#login'; account();});
}
function errorBox(error) { return `<p class="error" role="alert">${esc(error.message)}</p>`; }
function image(code, name) {return `<div class="art"><img src="${previewUrl(code)}" alt="${esc(name)} invitation preview"><p hidden>Preview unavailable. Please try again later.</p></div>`;}
function imageErrors() {app.querySelectorAll('img').forEach(img => img.addEventListener('error', () => {img.hidden = true; img.nextElementSibling.hidden = false;}));}
async function catalog(run) {
  templates = await api('/templates'); if(run !== generation) return;
  app.innerHTML = '<div class="eyebrow">A beautiful beginning</div><h1>Big moments.<br>Beautiful invitations.</h1><p>Find a design that feels like you. Make it the start of something unforgettable.</p><div class="toolbar"><label>Search templates<input id="search" type="search" placeholder="Find your style…"></label><label>Occasion<select id="category"><option value="">All occasions</option></select></label></div><div class="grid" id="results" aria-live="polite"></div>';
  const category = document.querySelector('#category');
  [...new Set(templates.map(t => t.category).filter(Boolean))].forEach(c => category.add(new Option(c,c)));
  function filter() {const q=document.querySelector('#search').value.toLowerCase(); const shown=templates.filter(t => (!category.value || t.category===category.value) && `${t.templateName} ${t.category}`.toLowerCase().includes(q)); document.querySelector('#results').innerHTML=shown.length ? shown.map(t=>`<article class="card">${image(t.templateCode,t.templateName)}<p class="eyebrow">${esc(t.category)}</p><h3>${esc(t.templateName)}</h3><div class="links"><a href="#preview/${encodeURIComponent(t.templateCode)}">Preview design ?</a></div></article>`).join('') : '<p class="empty">No templates found. Try another search or occasion.</p>'; imageErrors();}
  document.querySelector('#search').addEventListener('input',filter); category.addEventListener('change',filter); filter();
}
async function preview(code, run) {
  if(!templates.length) templates=await api('/templates'); if(run!==generation)return;
  const t=templates.find(t=>t.templateCode===code); if(!t)throw new Error('This template is unavailable. Return to the catalog to choose another.');
  app.innerHTML=`<div class="links"><a href="#catalog">? All templates</a></div><div class="split">${image(code,t.templateName)}<section><div class="eyebrow">${esc(t.category)}</div><h1>${esc(t.templateName)}</h1><p>A little glimpse of your big day. This sample shows the design; your names and event details come next.</p><button id="choose">Personalize this invitation</button><p class="note">Preview uses sample event details.</p></section></div>`;
  document.querySelector('#choose').onclick=()=>{pendingTemplate=code;location.hash=token ? `#create/${encodeURIComponent(code)}` : '#login';}; imageErrors();
}
function login() {
  app.innerHTML='<div class="split"><section><div class="eyebrow">Welcome back</div><h1>Your next celebration starts here.</h1><p>Sign in to personalize an invitation and bring everyone together.</p><a href="#catalog">Explore templates ?</a></section><form class="form card"><h2>Sign in</h2><label>Email address<input name="login" type="email" autocomplete="username" maxlength="190" required></label><label>Password<input name="password" type="password" autocomplete="current-password" maxlength="64" required></label><div id="form-message" aria-live="polite"></div><button>Sign in</button><p>Your session ends when you reload or close this page.</p></form></div>';
  app.querySelector('form').onsubmit=async event=>{event.preventDefault();const form=event.currentTarget;const button=form.querySelector('button');button.disabled=true;try {const result=await api('/auth/login',{method:'POST',body:JSON.stringify(Object.fromEntries(new FormData(form)))}); token=result.accessToken; form.reset(); account();location.hash=pendingTemplate ? `#create/${encodeURIComponent(pendingTemplate)}` : '#invitations';}catch(e){document.querySelector('#form-message').innerHTML=errorBox(e);}finally{button.disabled=false;}};
}
async function route() {
  const run=++generation; account();app.innerHTML='<p role="status">Loading…</p>';
  try {const [screen, raw] = location.hash.slice(1).split('/');const id=decodeURIComponent(raw || '');
    if(screen==='login')login(); else if(screen==='preview')await preview(id,run); else if(screen==='create')creator(id); else if(screen==='invitations')await invitations(run); else if(screen==='guests')await guests(id,run); else await catalog(run);
  } catch(e){if(run===generation)app.innerHTML=errorBox(e)+'<a href="#catalog">Return to templates</a> <button id="retry">Retry</button>';app.querySelector('#retry')?.addEventListener('click',route);}
}
window.addEventListener('hashchange',route);route();
function protectedScreen() { if(token)return true;location.hash='#login';return false; }
function creator(code) {
  if(!protectedScreen())return;
  app.innerHTML=`<a href="#preview/${encodeURIComponent(code)}">? Back to preview</a><div class="split"><section><div class="eyebrow">Make it yours</div><h1>A day to remember.</h1><p>Add your wedding details. We’ll create your invitation with the design you selected.</p>${image(code,'Selected design')}</section><form class="card"><h2>Your celebration</h2><label>Bride’s name<input name="brideName" maxlength="150" required></label><label>Groom’s name<input name="groomName" maxlength="150" required></label><label>Wedding date<input name="weddingDate" type="date" required></label><label>Venue<input name="venue" maxlength="300" required></label><label>City (optional)<input name="city" maxlength="100"></label><div id="form-message" aria-live="polite"></div><button>Create invitation</button></form></div>`;
  const now=new Date();document.querySelector('[name=weddingDate]').min=`${now.getFullYear()}-${String(now.getMonth()+1).padStart(2,'0')}-${String(now.getDate()).padStart(2,'0')}`;imageErrors();
  app.querySelector('form').onsubmit=async e=>{e.preventDefault();const form=e.currentTarget,button=form.querySelector('button');button.disabled=true;document.querySelector('#form-message').textContent='Creating your invitation…';try{const result=await api('/invitations',{method:'POST',body:JSON.stringify({...Object.fromEntries(new FormData(form)),templateCode:code})});pendingTemplate=null;location.hash=`#guests/${result.invitationId}`;}catch(error){document.querySelector('#form-message').innerHTML=errorBox(error);}finally{button.disabled=false;}};
}
async function invitations(run,page=0) {
  if(!protectedScreen())return;
  const data=await api(`/invitations?page=${page}&size=12`);if(run!==generation)return;
  app.innerHTML=`<div class="eyebrow">Your celebrations</div><h1>My invitations</h1><a class="button" href="#catalog">Create an invitation</a><div class="grid" style="margin-top:32px">${data.content.length?data.content.map(i=>`<article class="card"><h3>${esc(i.templateName)}</h3><p>Invitation #${esc(i.id)} · ${esc(i.status)}</p><a href="#guests/${i.id}">Manage guests ?</a></article>`).join(''):'<p class="empty">Your first celebration is waiting. Choose a template to get started.</p>'}</div><div class="links"><button id="prev" ${page===0?'disabled':''}>Previous</button><button id="next" ${data.last?'disabled':''}>Next</button></div>`;
  document.querySelector('#prev').onclick=()=>invitations(++generation,page-1).catch(showError);document.querySelector('#next').onclick=()=>invitations(++generation,page+1).catch(showError);
}
function showError(e){app.innerHTML=errorBox(e)+'<a href="#invitations">My invitations</a>';}
async function guests(id,run) {
  if(!protectedScreen())return;if(!/^\d+$/.test(id))throw new Error('Invalid invitation.');
  app.innerHTML=`<a href="#invitations">? My invitations</a><div class="eyebrow" style="margin-top:24px">Everyone together</div><h1>Guest dashboard</h1><p>Invitation #${esc(id)}</p><div class="links"><button class="secondary" data-download="image">Download PNG</button><button class="secondary" data-download="pdf">Download PDF</button></div><div id="download-message" aria-live="polite"></div><div id="summary" class="stats"></div><div class="split"><section><h2>Your guest list</h2><form id="filters" class="toolbar"><label>Search guests<input name="search" type="search"></label><label>RSVP status<select name="status"><option>ALL</option><option>PENDING</option><option>ACCEPTED</option><option>DECLINED</option><option>MAYBE</option></select></label><button>Apply filters</button></form><div id="guest-list" aria-live="polite"></div><div class="links"><button id="guest-prev">Previous</button><button id="guest-next">Next</button></div></section><form id="guest-form" class="card"><h2>Add a guest</h2><label>Guest name<input name="guestName" maxlength="150" required></label><label>Email (optional)<input name="email" type="email" maxlength="190"></label><label>Phone (optional, e.g. +919876543210)<input name="phoneNumber" type="tel" pattern="\+[1-9][0-9]{7,14}"></label><label>Household (optional)<input name="householdName" maxlength="150"></label><label>Invited seats<input name="invitedSeats" type="number" min="1" max="20" value="1" required></label><div id="guest-message" aria-live="polite"></div><button>Add guest</button></form></div>`;
  let page=0;
  async function refresh(){const query=new URLSearchParams(new FormData(document.querySelector('#filters')));query.set('page',page);query.set('size',20);const [data,summary]=await Promise.all([api(`/invitations/${id}/guests?${query}`),api(`/invitations/${id}/guests/summary`)]);if(run!==generation)return;
    document.querySelector('#summary').innerHTML=[['Guests',summary.totalGuests],['Awaiting reply',summary.pendingGuests],['Accepted',summary.acceptedGuests],['Attendees',summary.confirmedAttendees]].map(([label,value])=>`<div class="card"><strong>${esc(value)}</strong>${label}</div>`).join('');
    document.querySelector('#guest-list').innerHTML=data.content.length?`<div class="table-wrap"><table><thead><tr><th>Name</th><th>RSVP</th><th>Seats</th></tr></thead><tbody>${data.content.map(g=>`<tr><td>${esc(g.guestName)}</td><td>${esc(g.status)}</td><td>${esc(g.invitedSeats)}</td></tr>`).join('')}</tbody></table></div>`:'<p class="empty">No guests found. Add a guest or adjust your filters.</p>';
    document.querySelector('#guest-prev').disabled=page===0;document.querySelector('#guest-next').disabled=data.last;
  }
  const load=()=>refresh().catch(e=>{if(run===generation)document.querySelector('#guest-list').innerHTML=errorBox(e);});
  document.querySelector('#filters').onsubmit=e=>{e.preventDefault();page=0;load();};document.querySelector('#guest-prev').onclick=()=>{page--;load();};document.querySelector('#guest-next').onclick=()=>{page++;load();};
  document.querySelector('#guest-form').onsubmit=async e=>{e.preventDefault();const form=e.currentTarget,button=form.querySelector('button');button.disabled=true;try{const body=Object.fromEntries(new FormData(form));body.invitedSeats=Number(body.invitedSeats);await api(`/invitations/${id}/guests`,{method:'POST',body:JSON.stringify(body)});form.reset();document.querySelector('#guest-message').textContent='Guest added.';await load();}catch(error){document.querySelector('#guest-message').innerHTML=errorBox(error);}finally{button.disabled=false;}};
  app.querySelectorAll('[data-download]').forEach(button=>button.onclick=async()=>{button.disabled=true;try{const type=button.dataset.download;const response=await fetch(`/api/v1/invitations/${id}/${type}`,{headers:{Authorization:`Bearer ${token}`}});if(!response.ok)throw new Error(response.status===401?'Session expired. Sign in again.':'Download unavailable. Please try again.');const url=URL.createObjectURL(await response.blob());const link=document.createElement('a');link.href=url;link.download=`invitation-${id}.${type==='image'?'png':'pdf'}`;link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);}catch(error){document.querySelector('#download-message').innerHTML=errorBox(error);}finally{button.disabled=false;}});
  await load();
}

