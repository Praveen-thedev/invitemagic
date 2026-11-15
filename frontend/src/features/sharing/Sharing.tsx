import {useState} from 'react';
import {useQuery,useQueryClient} from '@tanstack/react-query';
import {api,frontendShare} from '../../api/client';
import type {Share} from '../../types/api';
import {Alert,Empty,Input,Notice,Submit,formValues,useAction} from '../../components/UI';
export function IssuedLink({share}:{share:Share}){const action=useAction();return <div className="issued-link"><p className="eyebrow">Your link is ready · #{share.id}</p><p>Save this link now. It cannot be retrieved later.</p><input aria-label="Shareable invitation link" readOnly value={frontendShare(share)} onFocus={e=>e.currentTarget.select()}/><button onClick={()=>void action.run(()=>navigator.clipboard.writeText(frontendShare(share)),()=>action.setMessage('Link copied.'))}>Copy link</button><Notice>{action.message}</Notice><Alert error={action.error}/><small>Anyone holding this link can access the invitation until it expires or is revoked.</small></div>;}
export function Sharing({id}:{id:string}){
  const query=useQuery({queryKey:['shares',id],queryFn:()=>api.shares(id)}),client=useQueryClient(),action=useAction();const [share,setShare]=useState<Share|null>(null);
  return <section className="panel sharing"><p className="eyebrow">An open invitation</p><h2>Share your celebration</h2><p>For a personal guest link, visit your guest list. This link lets anyone with it view and submit an anonymous RSVP.</p><Alert error={action.error||query.error}/>
    <form onSubmit={e=>{e.preventDefault();const v=formValues(e.currentTarget);if(share&&!window.confirm('Have you saved the previous link? It will no longer be displayed here.'))return;void action.run(()=>api.issue(id,v.expiresAt?new Date(v.expiresAt).toISOString():undefined),created=>{setShare(created);void client.invalidateQueries({queryKey:['shares',id]});});}}><Input label="Link expiry (optional)" name="expiresAt" type="datetime-local"/><Submit busy={action.pending}>Create share link</Submit></form>
    {share&&<IssuedLink share={share}/>}<h3>Your generic links</h3>{query.data?.length===0&&<Empty>No generic links yet.</Empty>}
    <ul className="link-list">{query.data?.map(link=><li key={link.id}><div><strong>Link #{link.id}</strong><small>{link.revokedAt?'Revoked':link.expiresAt?`Expires ${new Date(link.expiresAt).toLocaleString()}`:'No expiry'}</small></div><button disabled={action.pending||Boolean(link.revokedAt)} onClick={()=>{if(window.confirm(`Revoke link #${link.id}? Existing recipients will lose access.`))void action.run(()=>api.revoke(id,link.id),()=>{if(share?.id===link.id)setShare(null);void client.invalidateQueries({queryKey:['shares',id]});});}}>Revoke</button></li>)}</ul>
  </section>;
}
