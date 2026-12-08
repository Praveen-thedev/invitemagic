import {translate,useLocale,type Language,type MessageKey} from '../../i18n/locale';
import {useRef,useState} from 'react';
import {useParams} from 'react-router-dom';
import {useQuery} from '@tanstack/react-query';
import {api} from '../../api/client';
import type {PublicGuest,PublicInvitation as Invitation,ResponseStatus} from '../../types/api';
import {Alert,Download,Empty,Field,Image,Input,Loading,Notice,Submit,formValues,useAction} from '../../components/UI';
export function PublicInvitationPage({personal=false}:{personal?:boolean}){
  const {language,t}=useLocale();
  const {token=''}=useParams();
  const query=useQuery<Invitation|PublicGuest>({queryKey:['public',personal,token],queryFn:()=>personal?api.publicGuest(token):api.publicInvitation(token),gcTime:0,staleTime:Infinity});
  if(query.isPending)return <Loading/>;
  if(query.isError)return <section className="panel narrow"><h1>{t("ui.thisInvitationIsUnavailable")}</h1><p>{t("ui.theLinkMayHaveExpiredOrBeenRevoked")}</p><Alert error={query.error}/></section>;
  const guest='invitation' in query.data?query.data:null,invitation=guest?guest.invitation:query.data as Invitation;
  return <article className="public-invitation"><header><p className="eyebrow">{t("ui.togetherWithTheirFamilies")}</p>{guest&&<p className="salutation">{t('share.salutation',{name:guest.salutation})}</p>}<h1>{invitation.brideName}<em>{t('share.and')}</em>{invitation.groomName}</h1><p className="wedding-date">{new Date(invitation.weddingDate+'T12:00:00').toLocaleDateString(language==='hi'?'hi-IN':undefined,{day:'numeric',month:'long',year:'numeric'})}</p><p>{invitation.venue}{invitation.city?`, ${invitation.city}`:''}</p></header>
    <div className="public-grid"><section>{invitation.imageUrl?<Image path={invitation.imageUrl} alt={t("ui.weddingInvitation")}/>:<Empty>{t("ui.theImageIsUnavailable")}</Empty>}<div className="actions">{invitation.imageUrl&&<Download path={invitation.imageUrl} auth={false} label={t("ui.savePng")}/>}{invitation.pdfUrl&&<Download path={invitation.pdfUrl} auth={false} label={t("ui.savePdf")}/>}</div></section>
    <RsvpForm key={token} token={token} seats={guest?.invitedSeats||20} personal={personal}/></div><p className="muted">{t(personal?'share.privacy.personal':'share.privacy.general')}</p>
  </article>;
}
export function RsvpForm({token,seats,personal,locale,submitPersonal}:{token:string;seats:number;personal:boolean;locale?:Language;
  submitPersonal?:(reply:{response:ResponseStatus;attendeeCount:number})=>Promise<{id:number}>}){
  const {language}=useLocale();
  const t=(key:MessageKey,values?:Record<string,string|number>)=>translate(key,values,locale??language);
  const action=useAction();const [response,setResponse]=useState<ResponseStatus>('ATTENDING'),[done,setDone]=useState(false),[frozen,setFrozen]=useState(false),[formKey,setFormKey]=useState(0);
  const key=useRef(crypto.randomUUID());
  const submitted=useRef<{guestName:string;response:ResponseStatus;attendeeCount:number;message:string}|null>(null);
  return <section className="panel rsvp-card"><p className="eyebrow">{t("ui.wedLoveToCelebrateWithYou")}</p><h2>{t("ui.kindlyReply")}</h2><p>{personal?t("ui.yourResponseReplacesYourEarlierAnswer"):t("ui.replyForYourPartyRepeatClicksRetryThe")}</p><Alert error={action.error}/><Notice>{done?t("ui.thankYouYourResponseHasBeenRecorded"):frozen&&!personal?t("ui.yourDetailsAreKeptForASafeRetry"):''}</Notice>
    <form key={formKey} onSubmit={e=>{e.preventDefault();const v=formValues(e.currentTarget);const body=submitted.current&&!personal?submitted.current:{guestName:v.guestName||'',response,attendeeCount:response==='ATTENDING'?Number(v.attendeeCount):0,message:v.message||''};if(!personal){submitted.current=body;setFrozen(true);}const reply={response:body.response,attendeeCount:body.attendeeCount};void action.run(()=>personal?(submitPersonal?submitPersonal(reply):api.reply(token,reply)):api.anonymousReply(token,key.current,body),()=>setDone(true));}}>
      <fieldset disabled={action.pending||(!personal&&frozen)}><legend className="sr-only">{t("ui.yourRsvp")}</legend>{!personal&&<Input label={t("ui.yourName")} name="guestName" required maxLength={150}/>}
      <Field label={t("ui.willYouJoinUs")}><select value={response} onChange={e=>{setResponse(e.target.value as ResponseStatus);setDone(false);}}><option value="ATTENDING">{t("ui.joyfullyAttending")}</option><option value="DECLINED">{t("ui.regretfullyDecline")}</option><option value="MAYBE">{t("ui.stillDeciding")}</option></select></Field>
      {response==='ATTENDING'&&<Input label={t("ui.numberAttending")} name="attendeeCount" type="number" min={1} max={Math.min(seats,20)} defaultValue={1} required/>}
      {!personal&&<Field label={t("ui.aNoteForTheCoupleOptional")}><textarea name="message" maxLength={1000} rows={3}/></Field>}</fieldset>
      <p className="muted">{t("ui.theHostsRsvpWindowAndPartySizeSettings")}{" "}{personal?t(seats===1?'rsvp.seats.one':'rsvp.seats.many',{count:seats}):''}</p>
      <Submit busy={action.pending}>{done?(personal?t("ui.updateResponse"):t("ui.responseSaved")):frozen&&!personal?t("ui.retrySameResponse"):t("ui.sendResponse")}</Submit>
    </form>
    {!personal&&frozen&&<button onClick={()=>{if(window.confirm(t("ui.startANewResponseIfThePreviousRequest"))){key.current=crypto.randomUUID();submitted.current=null;setFrozen(false);setDone(false);setResponse('ATTENDING');setFormKey(k=>k+1);}}}>{t("ui.startAnotherResponse")}</button>}
  </section>;
}
