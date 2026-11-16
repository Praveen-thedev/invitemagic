import {useState,useRef} from 'react';
import {Link,useNavigate,useParams,useSearchParams} from 'react-router-dom';
import {useQuery,useQueryClient} from '@tanstack/react-query';
import {api,ApiError} from '../../api/client';
import type {Wedding} from '../../types/api';
import {Alert,Download,Empty,Field,Heading,Image,Input,InvitationNav,Loading,Notice,Pagination,Submit,PdfPreview,formValues,today,useAction} from '../../components/UI';
import {Sharing} from '../sharing/Sharing';
export function InvitationList({dashboard=false}:{dashboard?:boolean}){
  const [page,setPage]=useState(0),[filter,setFilter]=useState('');const query=useQuery({queryKey:['invitations',page],queryFn:()=>api.invitations(page)});
  const profile=useQuery({queryKey:['me'],queryFn:api.me,enabled:dashboard});
  return <><Heading eyebrow={dashboard?'Your celebration, at a glance':'Your collection'} title={dashboard?`Welcome${profile.data?', '+profile.data.displayName:''}`:'Your invitations'}><Link className="button" to="/invitations/new">Create an invitation <span aria-hidden="true">＋</span></Link></Heading>
    {dashboard&&<div className="dashboard-banner"><div><p className="eyebrow">Every detail, together</p><h2>A little planning.<br/>A lot to look forward to.</h2><p>Open an invitation to manage its guest list, share links, and RSVPs.</p></div><div className="stat"><strong>{query.data?.totalElements??'—'}</strong><span>Your invitations</span></div></div>}
    {dashboard&&query.data?.content[0]&&<DashboardOverview id={String(query.data.content[0].id)}/>}
    {!dashboard&&<Input label="Search this page" type="search" value={filter} onChange={e=>setFilter(e.target.value)} placeholder="Design name or invitation number"/>}
    <Alert error={query.error}/>{query.isPending&&<Loading/>}{query.data?.content.length===0&&<Empty>Your story starts here. <Link to="/templates">Find your invitation design.</Link></Empty>}
    {filter&&query.data?.content.length!==0&&query.data?.content.filter(i=>`${i.templateName} ${i.id}`.toLowerCase().includes(filter.toLowerCase())).length===0&&<Empty>No matches on this page. Try another page or clear the search.</Empty>}
    <div className="invitation-grid">{query.data?.content.filter(i=>`${i.templateName} ${i.id}`.toLowerCase().includes(filter.toLowerCase())).map(i=><article className="panel invitation-card" key={i.id}><div className="monogram" aria-hidden="true">✧</div><span className="badge">{i.status}</span><h2>{i.templateName}</h2><p>Invitation #{i.id} · {i.createdAt?new Date(i.createdAt).toLocaleDateString():'Recently created'}</p><Link className="text-link" to={`/invitations/${i.id}`}>Open invitation →</Link></article>)}</div>
    {query.data&&<Pagination page={page} total={query.data.totalPages} onChange={setPage}/>}
  </>;
}
function DashboardOverview({id}:{id:string}){const guests=useQuery({queryKey:['guest-summary',id],queryFn:()=>api.guestSummary(id)}),responses=useQuery({queryKey:['rsvp-summary',id],queryFn:()=>api.rsvpSummary(id)});return <section><h2>Your latest celebration · #{id}</h2><Alert error={guests.error||responses.error}/>{guests.data&&responses.data&&<div className="stats"><div><strong>{guests.data.totalGuests}</strong>Invited guest parties</div><div><strong>{guests.data.pendingGuests}</strong>Guests awaiting reply</div><div><strong>{responses.data.totalResponses}</strong>Total RSVP responses</div><div><strong>{responses.data.confirmedAttendees}</strong>Submitted attendee estimate</div></div>}<p className="muted">This overview covers your latest invitation only. RSVP estimates include anonymous replies. <Link to={`/invitations/${id}/rsvps`}>Review responses</Link></p></section>;}
export function InvitationForm({edit=false}:{edit?:boolean}){
  const {id=''}=useParams(),[params]=useSearchParams();const navigate=useNavigate(),client=useQueryClient(),action=useAction();
  const pendingCreation=useRef<{key:string;body:Wedding}|null>(null);
  const [frozen,setFrozen]=useState(false);
  const templates=useQuery({queryKey:['templates'],queryFn:api.templates});
  const detail=useQuery({queryKey:['invitation',id],queryFn:()=>api.invitation(id),enabled:edit});
  if(edit&&detail.isPending)return <Loading/>;
  if(edit&&detail.isError)return <Alert error={detail.error}/>;
  return <>{edit&&<InvitationNav id={id}/>}<Heading eyebrow={edit?'Make it personal':'A beautiful beginning'} title={edit?'Refine your invitation':'Let’s create your invitation'}/>
    <div className="split form-split"><section className="panel"><Alert error={action.error}/><Alert error={templates.error}/>
      {edit&&<p className="notice">Enter only the fields you want to change. Blank fields keep their current values. The current preview is shown alongside.</p>}
      <form onSubmit={e=>{e.preventDefault();const values=formValues(e.currentTarget);const body=Object.fromEntries(Object.entries(values).filter(([,v])=>v.trim()!=='')) as Partial<Wedding>;
        if(edit&&Object.keys(body).length===0){action.setMessage('Enter at least one change.');return;}
        void action.run(async()=>{if(edit){await api.edit(id,body);await client.invalidateQueries();navigate(`/invitations/${id}`);}else{
          if(!pendingCreation.current)pendingCreation.current={key:crypto.randomUUID(),body:body as Wedding};
          setFrozen(true);
          const pending=pendingCreation.current;
          try {
            const created=await api.create(pending.body,pending.key);
            await client.invalidateQueries({queryKey:['invitations']});
            if(created.status==='GENERATED'){pendingCreation.current=null;navigate(`/invitations/${created.invitationId}`);}
            else action.setMessage(`Invitation #${created.invitationId} is still processing. Retry this request shortly.`);
          } catch(error) {
            if(error instanceof ApiError&&error.status===400){pendingCreation.current=null;setFrozen(false);}
            throw error;
          }
        }});}}>
        <fieldset disabled={!edit&&frozen}><legend className="sr-only">Wedding details</legend>
        <div className="form-grid"><Input label="Bride’s name" name="brideName" required={!edit} maxLength={150}/><Input label="Groom’s name" name="groomName" required={!edit} maxLength={150}/></div>
        <Input label="Wedding date" name="weddingDate" type="date" required={!edit} min={today()}/>
        <Input label="Venue" name="venue" required={!edit} maxLength={300}/><Input label="City" name="city" maxLength={100}/>
        <Field label="Invitation design"><select name="templateCode" required={!edit} defaultValue={edit?'':params.get('template')||''}><option value="">{edit?'Keep current design':'Choose a design'}</option>{templates.data?.map(t=><option key={t.id} value={t.templateCode}>{t.templateName}</option>)}</select></Field>
        </fieldset>
        <p className="muted">{edit?'Regeneration changes the files viewed through your existing shared links. Previous output is retained on confirmed failure; reload details if a server error occurs.':'We’ll generate a PNG and PDF. This may take a little time.'}</p>
        {!edit&&frozen&&<p className="notice">Retries reuse your original details and creation key. Start a new invitation to change these details.</p>}
        <Notice>{action.message}</Notice><Submit busy={action.pending}>{edit?'Save & regenerate':frozen?'Retry generation':'Generate invitation'}</Submit>
        {!edit&&frozen&&<button type="button" disabled={action.pending} onClick={()=>{if(window.confirm('Start a separate invitation? The previous request may already have created one.')){pendingCreation.current=null;setFrozen(false);action.setMessage('');}}}>Start a new invitation</button>}
      </form>
    </section><aside>{edit&&detail.data?.imageUrl?<Image path={detail.data.imageUrl} auth alt="Current invitation"/>:<div className="paper-note"><span aria-hidden="true">✧</span><h2>From a lovely idea<br/>to a lasting memory.</h2><p>Your design will appear here after generation.</p><Link to="/templates">Explore the collection</Link></div>}</aside></div>
  </>;
}
export function InvitationDetail(){const {id=''}=useParams();const query=useQuery({queryKey:['invitation',id],queryFn:()=>api.invitation(id)});if(query.isPending)return <Loading/>;if(query.isError)return <Alert error={query.error}/>;const i=query.data;return <><InvitationNav id={id}/><Heading eyebrow={`Invitation #${i.id}`} title={i.templateName}><span className="badge">{i.status}</span></Heading><div className="split"><div>{i.imageUrl?<Image key={i.imageUrl+i.createdAt} path={i.imageUrl} auth alt="Your generated wedding invitation"/>:<Empty>Your preview is not available yet.</Empty>}<div className="actions">{i.imageUrl&&<Download path={i.imageUrl} label="Download PNG"/>}{i.pdfUrl&&<Download path={i.pdfUrl} label="Download PDF"/>}</div>{i.pdfUrl&&<PdfPreview path={i.pdfUrl}/>}</div><div><section className="panel"><p className="eyebrow">Next, bring your people together</p><h2>Good things are shared.</h2><p>Add your guests, enable RSVPs and send each person a personal link.</p><div className="actions"><Link className="button" to={`/invitations/${id}/guests`}>Manage guests</Link><Link to={`/invitations/${id}/rsvps`}>RSVP settings</Link></div></section><Sharing id={id}/><p className="muted">Downloads are fetched privately with your current session.</p></div></div></>;}


