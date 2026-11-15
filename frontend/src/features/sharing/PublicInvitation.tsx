import {useRef,useState} from 'react';
import {useParams} from 'react-router-dom';
import {useQuery} from '@tanstack/react-query';
import {api} from '../../api/client';
import type {PublicGuest,PublicInvitation as Invitation,ResponseStatus} from '../../types/api';
import {Alert,Download,Empty,Field,Image,Input,Loading,Notice,Submit,formValues,useAction} from '../../components/UI';
export function PublicInvitationPage({personal=false}:{personal?:boolean}){
  const {token=''}=useParams();
  const query=useQuery<Invitation|PublicGuest>({queryKey:['public',personal,token],queryFn:()=>personal?api.publicGuest(token):api.publicInvitation(token),gcTime:0,staleTime:Infinity});
  if(query.isPending)return <Loading/>;
  if(query.isError)return <section className="panel narrow"><h1>This invitation is unavailable</h1><p>The link may have expired or been revoked. Please contact your host.</p><Alert error={query.error}/></section>;
  const guest='invitation' in query.data?query.data:null,invitation=guest?guest.invitation:query.data as Invitation;
  return <article className="public-invitation"><header><p className="eyebrow">Together with their families</p>{guest&&<p className="salutation">Dear {guest.salutation}, you’re invited</p>}<h1>{invitation.brideName}<em>&</em>{invitation.groomName}</h1><p className="wedding-date">{new Date(invitation.weddingDate+'T12:00:00').toLocaleDateString(undefined,{day:'numeric',month:'long',year:'numeric'})}</p><p>{invitation.venue}{invitation.city?`, ${invitation.city}`:''}</p></header>
    <div className="public-grid"><section>{invitation.imageUrl?<Image path={invitation.imageUrl} alt="Wedding invitation"/>:<Empty>The image is unavailable.</Empty>}<div className="actions">{invitation.imageUrl&&<Download path={invitation.imageUrl} auth={false} label="Save PNG"/>}{invitation.pdfUrl&&<Download path={invitation.pdfUrl} auth={false} label="Save PDF"/>}</div></section>
    <RsvpForm key={token} token={token} seats={guest?.invitedSeats||20} personal={personal}/></div><p className="muted">Keep this invitation link private. Anyone with it can view the invitation{personal?' and update this guest’s response':''}.</p>
  </article>;
}
export function RsvpForm({token,seats,personal}:{token:string;seats:number;personal:boolean}){
  const action=useAction();const [response,setResponse]=useState<ResponseStatus>('ATTENDING'),[done,setDone]=useState(false),[frozen,setFrozen]=useState(false),[formKey,setFormKey]=useState(0);
  const key=useRef(crypto.randomUUID());
  const submitted=useRef<{guestName:string;response:ResponseStatus;attendeeCount:number;message:string}|null>(null);
  return <section className="panel rsvp-card"><p className="eyebrow">We’d love to celebrate with you</p><h2>Kindly reply</h2><p>{personal?'Your response replaces your earlier answer.':'Reply for your party. Repeat clicks retry the same submission.'}</p><Alert error={action.error}/><Notice>{done?'Thank you. Your response has been recorded.':frozen&&!personal?'Your details are kept for a safe retry. Retrying will not create a second response.':''}</Notice>
    <form key={formKey} onSubmit={e=>{e.preventDefault();const v=formValues(e.currentTarget);const body=submitted.current&&!personal?submitted.current:{guestName:v.guestName||'',response,attendeeCount:response==='ATTENDING'?Number(v.attendeeCount):0,message:v.message||''};if(!personal){submitted.current=body;setFrozen(true);}void action.run(()=>personal?api.reply(token,{response:body.response,attendeeCount:body.attendeeCount}):api.anonymousReply(token,key.current,body),()=>setDone(true));}}>
      <fieldset disabled={action.pending||(!personal&&frozen)}><legend className="sr-only">Your RSVP</legend>{!personal&&<Input label="Your name" name="guestName" required maxLength={150}/>}
      <Field label="Will you join us?"><select value={response} onChange={e=>{setResponse(e.target.value as ResponseStatus);setDone(false);}}><option value="ATTENDING">Joyfully attending</option><option value="DECLINED">Regretfully decline</option><option value="MAYBE">Still deciding</option></select></Field>
      {response==='ATTENDING'&&<Input label="Number attending" name="attendeeCount" type="number" min={1} max={Math.min(seats,20)} defaultValue={1} required/>}
      {!personal&&<Field label="A note for the couple (optional)"><textarea name="message" maxLength={1000} rows={3}/></Field>}</fieldset>
      <p className="muted">The host’s RSVP window and party-size settings apply. {personal?`Your invitation includes up to ${seats} seat${seats===1?'':'s'}.`:''}</p>
      <Submit busy={action.pending}>{done?(personal?'Update response':'Response saved'):frozen&&!personal?'Retry same response':'Send response'}</Submit>
    </form>
    {!personal&&frozen&&<button onClick={()=>{if(window.confirm('Start a new response? If the previous request reached the host, a new submission can create another record.')){key.current=crypto.randomUUID();submitted.current=null;setFrozen(false);setDone(false);setResponse('ATTENDING');setFormKey(k=>k+1);}}}>Start another response</button>}
  </section>;
}
