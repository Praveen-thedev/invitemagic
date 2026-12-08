import {useState,useRef} from 'react';
import {Link,NavLink,Outlet,useNavigate,useOutletContext,useParams,useSearchParams} from 'react-router-dom';
import {useQuery,useQueryClient} from '@tanstack/react-query';
import {api,ApiError} from '../../api/client';
import type {Invitation,Wedding} from '../../types/api';
import {Alert,Download,Empty,Field,Heading,Image,Input,InvitationNav,Loading,Notice,Pagination,Submit,PdfPreview,formValues,today,useAction} from '../../components/UI';
import {previewPath,templateName,statusLabel,useLocale,type Language} from '../../i18n/locale';
import {CinematicPreview} from '../cinematic/CinematicPreview';
import {CeremonySchedule} from '../ceremonies/CeremonySchedule';
import {InvitationMessaging} from '../messaging/InvitationMessaging';
import {Sharing} from '../sharing/Sharing';
export function InvitationList({dashboard=false}:{dashboard?:boolean}){
  const {language,t}=useLocale();
  const [page,setPage]=useState(0),[filter,setFilter]=useState('');const query=useQuery({queryKey:['invitations',page],queryFn:()=>api.invitations(page)});
  const profile=useQuery({queryKey:['me'],queryFn:api.me,enabled:dashboard});
  return <><Heading eyebrow={dashboard?t("ui.yourCelebrationAtAGlance"):t("ui.yourCollection")} title={dashboard?t('dashboard.welcome',{suffix:profile.data?', '+profile.data.displayName:''}):t("ui.yourInvitations")}><Link className="button" to={dashboard?"/invitations/new":"/invitations/new/studio"}>{t("ui.createAnInvitation")}{" "}<span aria-hidden="true">＋</span></Link></Heading>
    {dashboard&&<div className="dashboard-banner"><div><p className="eyebrow">{t("ui.everyDetailTogether")}</p><h2>{t("ui.aLittlePlanning")}<br/>{t("ui.aLotToLookForwardTo")}</h2><p>{t("ui.openAnInvitationToManageItsGuestList")}</p></div><div className="stat"><strong>{query.data?.totalElements??'—'}</strong><span>{t("ui.yourInvitations")}</span></div></div>}
    {dashboard&&query.data?.content[0]&&<DashboardOverview id={String(query.data.content[0].id)}/>}
    {!dashboard&&<Input label={t("ui.searchThisPage")} type="search" value={filter} onChange={e=>setFilter(e.target.value)} placeholder={t("ui.designNameOrInvitationNumber")}/>}
    <Alert error={query.error}/>{query.isPending&&<Loading/>}{query.data?.content.length===0&&<Empty>{t("ui.yourStoryStartsHere")}{" "}<Link to="/templates">{t("ui.findYourInvitationDesign")}</Link></Empty>}
    {filter&&query.data?.content.length!==0&&query.data?.content.filter(i=>`${i.templateName} ${templateName(i.templateCode,i.templateName,language)} ${i.id}`.toLowerCase().includes(filter.toLowerCase())).length===0&&<Empty>{t("ui.noMatchesOnThisPageTryAnotherPage")}</Empty>}
    <div className="invitation-grid">{query.data?.content.filter(i=>`${i.templateName} ${templateName(i.templateCode,i.templateName,language)} ${i.id}`.toLowerCase().includes(filter.toLowerCase())).map(i=><article className="panel invitation-card" key={i.id}><div className="monogram" aria-hidden="true">✧</div><span className="badge">{statusLabel(i.status,language)}</span><h2>{templateName(i.templateCode,i.templateName,language)}</h2><p>{t("ui.invitationNumberPrefix")}{i.id} · {i.createdAt?new Date(i.createdAt).toLocaleDateString(language==='hi'?'hi-IN':undefined):t("ui.recentlyCreated")}</p><Link className="text-link" to={`/invitations/${i.id}`}>{t("ui.openInvitation")}</Link></article>)}</div>
    {query.data&&<Pagination page={page} total={query.data.totalPages} onChange={setPage}/>}
  </>;
}
function DashboardOverview({id}:{id:string}){
  const {t}=useLocale();const guests=useQuery({queryKey:['guest-summary',id],queryFn:()=>api.guestSummary(id)}),responses=useQuery({queryKey:['rsvp-summary',id],queryFn:()=>api.rsvpSummary(id)});return <section><h2>{t("ui.yourLatestCelebration")}{id}</h2><Alert error={guests.error||responses.error}/>{guests.data&&responses.data&&<div className="stats"><div><strong>{guests.data.totalGuests}</strong>{t("ui.invitedGuestParties")}</div><div><strong>{guests.data.pendingGuests}</strong>{t("ui.guestsAwaitingReply")}</div><div><strong>{responses.data.totalResponses}</strong>{t("ui.totalRsvpResponses")}</div><div><strong>{responses.data.confirmedAttendees}</strong>{t("ui.submittedAttendeeEstimate")}</div></div>}<p className="muted">{t("ui.thisOverviewCoversYourLatestInvitationOnlyRsvp")}{" "}<Link to={`/invitations/${id}/rsvps`}>{t("ui.reviewResponses")}</Link></p></section>;}
export function InvitationForm({edit=false}:{edit?:boolean}){
  const {id=''}=useParams(),[params]=useSearchParams();const navigate=useNavigate(),client=useQueryClient(),action=useAction();
  const {language,t}=useLocale();
  const [cardLanguage,setCardLanguage]=useState<Language>(params.get('language')==='hi'?'hi':'en');
  const [design,setDesign]=useState(edit?'':params.get('template')||'');
  const [invalidField,setInvalidField]=useState<{name:string; required:boolean}|null>(null);
  const pendingCreation=useRef<{key:string;body:Wedding}|null>(null);
  const [frozen,setFrozen]=useState(false);
  const templates=useQuery({queryKey:['templates'],queryFn:api.templates});
  const detail=useQuery({queryKey:['invitation',id],queryFn:()=>api.invitation(id),enabled:edit});
  const selected=templates.data?.find(template=>template.templateCode===design);
  if(edit&&detail.isPending)return <Loading/>;
  if(edit&&detail.isError)return <Alert error={detail.error}/>;
  return <>{edit&&<InvitationNav id={id}/>}<Heading eyebrow={edit?t("ui.makeItPersonal"):t("ui.aBeautifulBeginning")} title={edit?t("ui.refineYourInvitation"):t('invitation.create.title')}/>
    <div className="split form-split"><section className="panel"><Alert error={action.error}/><Alert error={templates.error}/>
      {edit&&<p className="notice">{t("ui.enterOnlyTheFieldsYouWantToChange")}</p>}
      <form noValidate={!edit} onInput={()=>setInvalidField(null)} onSubmit={e=>{e.preventDefault();
        if(!edit&&!frozen){
          const invalid=Array.from(e.currentTarget.elements).find((control): control is HTMLInputElement|HTMLSelectElement=>
            (control instanceof HTMLInputElement||control instanceof HTMLSelectElement)&&(!control.validity.valid||(control.required&&!control.value.trim())));
          if(invalid){setInvalidField({name:invalid.name,required:invalid.required&&!invalid.value.trim()});invalid.focus();return;}
          setInvalidField(null);
        }
        const values=formValues(e.currentTarget);const body=Object.fromEntries(Object.entries(values).filter(([,v])=>v.trim()!=='')) as Partial<Wedding>;
        if(edit&&Object.keys(body).length===0){action.setMessage(t("ui.enterAtLeastOneChange"));return;}
        void action.run(async()=>{if(edit){await api.edit(id,body);await client.invalidateQueries();navigate(`/invitations/${id}`);}else{
          if(!pendingCreation.current)pendingCreation.current={key:crypto.randomUUID(),body:body as Wedding};
          setFrozen(true);
          const pending=pendingCreation.current;
          try {
            const created=await api.create(pending.body,pending.key);
            await client.invalidateQueries({queryKey:['invitations']});
            if(created.status==='GENERATED'){pendingCreation.current=null;navigate(`/invitations/${created.invitationId}`);}
            else action.setMessage(t('invitation.create.processing',{id:created.invitationId}));
          } catch(error) {
            if(error instanceof ApiError&&error.status===400){pendingCreation.current=null;setFrozen(false);}
            throw error;
          }
        }});}}>
        {invalidField&&<p className="alert" id="invitation-form-error" role="alert">{t(invalidField.required?'invitation.create.required':invalidField.name==='weddingDate'?'invitation.create.dateError':'invitation.create.validation')}</p>}
        <fieldset disabled={!edit&&frozen}><legend className="sr-only">{t("ui.weddingDetails")}</legend>
        <div className="form-grid"><Input label={t("invitation.create.bride")} name="brideName" aria-invalid={invalidField?.name==='brideName'} aria-describedby={invalidField?.name==='brideName'?'invitation-form-error':undefined} required={!edit} maxLength={150}/><Input label={t("invitation.create.groom")} name="groomName" aria-invalid={invalidField?.name==='groomName'} aria-describedby={invalidField?.name==='groomName'?'invitation-form-error':undefined} required={!edit} maxLength={150}/></div>
        <Input label={t("invitation.create.weddingDate")} name="weddingDate" aria-invalid={invalidField?.name==='weddingDate'} aria-describedby={invalidField?.name==='weddingDate'?'invitation-form-error':undefined} type="date" required={!edit} min={today()}/>
        <Input label={t("invitation.create.venue")} name="venue" aria-invalid={invalidField?.name==='venue'} aria-describedby={invalidField?.name==='venue'?'invitation-form-error':undefined} required={!edit} maxLength={300}/><Input label={t("invitation.create.city")} name="city" maxLength={100}/>
        <Field label={t("invitation.create.design")}><select aria-label={t('invitation.create.design')} name="templateCode" required={!edit} value={design} onChange={e=>setDesign(e.target.value)} aria-invalid={invalidField?.name==='templateCode'} aria-describedby={invalidField?.name==='templateCode'?'invitation-form-error':undefined}><option value="">{edit?t("ui.keepCurrentDesign"):t("ui.chooseADesign")}</option>{templates.data?.map(t=><option key={t.id} value={t.templateCode}>{templateName(t.templateCode,t.templateName,language)}</option>)}</select></Field>
        {!edit&&<><Field label={t('invitation.create.cardLanguage')}><select aria-label={t('invitation.create.cardLanguage')} name="language" value={cardLanguage} aria-describedby="card-language-help" onChange={e=>setCardLanguage(e.target.value as Language)}><option value="en" lang="en">English</option><option value="hi" lang="hi">हिन्दी</option></select></Field><small id="card-language-help">{t('invitation.create.cardHelp')}</small></>}
        </fieldset>
        <p className="muted">{edit?t("ui.regenerationChangesTheFilesViewedThroughYourExisting"):t("ui.wellGenerateAPngAndPdfThisMay")}</p>
        {!edit&&frozen&&<p className="notice">{t("ui.retriesReuseYourOriginalDetailsAndCreationKey")}</p>}
        <Notice>{action.message}</Notice><Submit busy={action.pending}>{edit?t("ui.saveRegenerate"):frozen?t("ui.retryGeneration"):t("invitation.create.generate")}</Submit>
        {!edit&&frozen&&<button type="button" disabled={action.pending} onClick={()=>{if(window.confirm(t("ui.startASeparateInvitationThePreviousRequestMay"))){pendingCreation.current=null;setFrozen(false);action.setMessage('');}}}>{t("ui.startANewInvitation")}</button>}
      </form>
    </section><aside>{edit&&detail.data?.imageUrl?<Image path={detail.data.imageUrl} auth alt={t("ui.currentInvitation")}/>:!edit&&selected?<><Image path={previewPath(selected.previewUrl,cardLanguage)} alt={t('invitation.create.sample')}/><p className="muted">{t('invitation.create.sampleHelp')}</p></>:<div className="paper-note"><span aria-hidden="true">✧</span><h2>{t("ui.fromALovelyIdea")}<br/>{t("ui.toALastingMemory")}</h2><p>{t("ui.yourDesignWillAppearHereAfterGeneration")}</p><Link to="/templates">{t("ui.exploreTheCollection")}</Link></div>}</aside></div>
  </>;
}
type InvitationContext = {id:string; invitation:Invitation};
const invitationTabs = [
  {path:'.',label:'invitation.overview'},
  {path:'cinematic',label:'invitation.cinematicStudio'},
  {path:'website',label:'website.tab'},
] as const;

export function InvitationDetail(){
  const {language,t}=useLocale();
  const {id=''}=useParams();
  const query=useQuery({queryKey:['invitation',id],queryFn:({signal})=>api.invitation(id,signal)});
  if(query.isPending)return <Loading/>;
  if(query.isError)return <Alert error={query.error}/>;
  const invitation=query.data;
  return <>
    <Heading eyebrow={t('invitation.number',{id:invitation.id})} title={templateName(invitation.templateCode,invitation.templateName,language)}>
      <span className="badge">{statusLabel(invitation.status,language)}</span>
    </Heading>
    <nav className="invitation-tabs" aria-label={t('invitation.sections')}>
      {invitationTabs.map(({path,label})=><NavLink key={path} to={path} end>{t(label)}</NavLink>)}
    </nav>
    <Outlet context={{id,invitation} satisfies InvitationContext}/>
  </>;
}

export function InvitationOverview(){
  const {t}=useLocale();
  const {id,invitation:i}=useOutletContext<InvitationContext>();
  return <>
    <InvitationNav id={id} includeInvitation={false}/>
    <div className="split"><div>{i.imageUrl?<Image key={i.imageUrl+i.createdAt} path={i.imageUrl} auth alt={t("ui.yourGeneratedWeddingInvitation")}/>:<Empty>{t("ui.yourPreviewIsNotAvailableYet")}</Empty>}<div className="actions">{i.imageUrl&&<Download path={i.imageUrl} label={t("ui.downloadPng")}/>}{i.pdfUrl&&<Download path={i.pdfUrl} label={t("ui.downloadPdf")}/>}</div>{i.pdfUrl&&<PdfPreview path={i.pdfUrl}/>}</div><div><section className="panel"><p className="eyebrow">{t("ui.nextBringYourPeopleTogether")}</p><h2>{t("ui.goodThingsAreShared")}</h2><p>{t("ui.addYourGuestsEnableRsvpsAndSendEach")}</p><div className="actions"><Link className="button" to={`/invitations/${id}/guests`}>{t("ui.manageGuests")}</Link><Link to={`/invitations/${id}/rsvps`}>{t("ui.rsvpSettings")}</Link></div></section><CeremonySchedule key={id+':'+i.eventId} id={id} eventId={i.eventId}/><Sharing id={id}/><InvitationMessaging key={id} id={id} cardLanguage={i.language}/><p className="muted">{t("ui.downloadsAreFetchedPrivatelyWithYourCurrentSession")}</p></div></div>
  </>;
}

export function InvitationCinematicStudio(){
  const {id,invitation}=useOutletContext<InvitationContext>();
  return <CinematicPreview key={id+':'+invitation.eventId} id={id}
    eventId={invitation.eventId} cardLanguage={invitation.language}/>;
}
