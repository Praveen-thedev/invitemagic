import {statusLabel,useLocale} from '../../i18n/locale';
import {useState} from 'react';
import {useParams} from 'react-router-dom';
import {useQuery,useQueryClient} from '@tanstack/react-query';
import {api} from '../../api/client';
import {Alert,Empty,Field,Heading,Input,InvitationNav,Loading,Notice,Pagination,Submit,formValues,useAction} from '../../components/UI';
export function RsvpManagement(){
  const {language,t}=useLocale();
  const {id=''}=useParams(),client=useQueryClient(),action=useAction();const [page,setPage]=useState(0);
  const query=useQuery({queryKey:['rsvps',id,page],queryFn:()=>api.rsvps(id,page)});
  const summary=useQuery({queryKey:['rsvp-summary',id],queryFn:()=>api.rsvpSummary(id)});
  return <><InvitationNav id={id}/><Heading eyebrow={t("ui.aSeatAtYourCelebration")} title={t("ui.responsesAttendance")}><button onClick={()=>{void query.refetch();void summary.refetch();}}>{t("ui.refreshResponses")}</button></Heading>
    <Alert error={query.error||summary.error}/>{summary.data&&<div className="stats"><div><strong>{summary.data.totalResponses}</strong>{t("ui.responses")}</div><div><strong>{summary.data.attendingResponses}</strong>{t("ui.attending")}</div><div><strong>{summary.data.declinedResponses}</strong>{t("ui.declined")}</div><div><strong>{summary.data.maybeResponses}</strong>{t("ui.maybe")}</div><div><strong>{summary.data.confirmedAttendees}</strong>{t("ui.confirmedAttendees")}</div></div>}
    <p className="muted">{t("ui.submittedEstimatesIncludeAnonymousResponsesAndActiveGuests")}</p>
    <div className="guest-layout"><section>{query.isPending&&<Loading/>}{query.data?.content.length===0?<Empty>{t("ui.noResponsesYetEnableRsvpsAndSendYour")}</Empty>:<div className="table-wrap"><table><caption className="sr-only">{t("ui.rsvpResponses")}</caption><thead><tr><th>{t("ui.guest")}</th><th>{t("ui.response")}</th><th>{t("ui.attendees")}</th><th>{t("ui.message")}</th></tr></thead><tbody>{query.data?.content.map(r=><tr key={r.id}><td>{r.guestName}</td><td><span className="badge">{statusLabel(r.response,language)}</span></td><td>{r.attendeeCount}</td><td>{r.message||'—'}</td></tr>)}</tbody></table></div>}{query.data&&<Pagination page={page} total={query.data.totalPages} onChange={setPage}/>}</section>
    <aside className="panel"><h2>{t("ui.setYourRsvpWindow")}</h2><p>{t("ui.theApiDoesNotExposeCurrentSettingsChoose")}</p><Alert error={action.error}/><Notice>{action.message}</Notice><form onSubmit={e=>{e.preventDefault();const v=formValues(e.currentTarget);void action.run(()=>api.settings(id,{enabled:v.enabled==='yes',deadline:v.deadline?new Date(v.deadline).toISOString():null,maxPartySize:Number(v.maxPartySize)}),()=>{action.setMessage(t("ui.rsvpSettingsApplied"));void client.invalidateQueries({queryKey:['rsvp-summary',id]});});}}><Field label={t("ui.acceptResponses")}><select name="enabled" required defaultValue=""><option value="" disabled>{t("ui.chooseASetting")}</option><option value="yes">{t("ui.openRsvps")}</option><option value="no">{t("ui.closeRsvps")}</option></select></Field><Input label={t("ui.deadlineOptionalLocalTime")} name="deadline" type="datetime-local"/><Input label={t("ui.maximumPartySize")} name="maxPartySize" type="number" min={1} max={20} defaultValue={5} required/><Submit busy={action.pending}>{t("ui.applyAllSettings")}</Submit></form></aside></div>
  </>;
}

