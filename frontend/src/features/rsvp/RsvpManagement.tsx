import {useState} from 'react';
import {useParams} from 'react-router-dom';
import {useQuery,useQueryClient} from '@tanstack/react-query';
import {api} from '../../api/client';
import {Alert,Empty,Field,Heading,Input,InvitationNav,Loading,Notice,Pagination,Submit,formValues,useAction} from '../../components/UI';
export function RsvpManagement(){
  const {id=''}=useParams(),client=useQueryClient(),action=useAction();const [page,setPage]=useState(0);
  const query=useQuery({queryKey:['rsvps',id,page],queryFn:()=>api.rsvps(id,page)});
  const summary=useQuery({queryKey:['rsvp-summary',id],queryFn:()=>api.rsvpSummary(id)});
  return <><InvitationNav id={id}/><Heading eyebrow="A seat at your celebration" title="Responses & attendance"><button onClick={()=>{void query.refetch();void summary.refetch();}}>Refresh responses</button></Heading>
    <Alert error={query.error||summary.error}/>{summary.data&&<div className="stats"><div><strong>{summary.data.totalResponses}</strong>Responses</div><div><strong>{summary.data.attendingResponses}</strong>Attending</div><div><strong>{summary.data.declinedResponses}</strong>Declined</div><div><strong>{summary.data.maybeResponses}</strong>Maybe</div><div><strong>{summary.data.confirmedAttendees}</strong>Confirmed attendees</div></div>}
    <p className="muted">Submitted estimates include anonymous responses and active guests’ current answers. Guest-list totals are shown separately in Guests.</p>
    <div className="guest-layout"><section>{query.isPending&&<Loading/>}{query.data?.content.length===0?<Empty>No responses yet. Enable RSVPs and send your invitation.</Empty>:<div className="table-wrap"><table><caption className="sr-only">RSVP responses</caption><thead><tr><th>Guest</th><th>Response</th><th>Attendees</th><th>Message</th></tr></thead><tbody>{query.data?.content.map(r=><tr key={r.id}><td>{r.guestName}</td><td><span className="badge">{r.response}</span></td><td>{r.attendeeCount}</td><td>{r.message||'—'}</td></tr>)}</tbody></table></div>}{query.data&&<Pagination page={page} total={query.data.totalPages} onChange={setPage}/>}</section>
    <aside className="panel"><h2>Set your RSVP window</h2><p>The API does not expose current settings. Choose every setting below before applying; leaving the deadline empty removes it.</p><Alert error={action.error}/><Notice>{action.message}</Notice><form onSubmit={e=>{e.preventDefault();const v=formValues(e.currentTarget);void action.run(()=>api.settings(id,{enabled:v.enabled==='yes',deadline:v.deadline?new Date(v.deadline).toISOString():null,maxPartySize:Number(v.maxPartySize)}),()=>{action.setMessage('RSVP settings applied.');void client.invalidateQueries({queryKey:['rsvp-summary',id]});});}}><Field label="Accept responses"><select name="enabled" required defaultValue=""><option value="" disabled>Choose a setting</option><option value="yes">Open RSVPs</option><option value="no">Close RSVPs</option></select></Field><Input label="Deadline (optional, local time)" name="deadline" type="datetime-local"/><Input label="Maximum party size" name="maxPartySize" type="number" min={1} max={20} defaultValue={5} required/><Submit busy={action.pending}>Apply all settings</Submit></form></aside></div>
  </>;
}

