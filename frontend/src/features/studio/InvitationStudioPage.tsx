import {useEffect,useRef,useState} from 'react';
import {useQuery,useQueryClient} from '@tanstack/react-query';
import {Link,Navigate,useNavigate,useParams,useSearchParams} from 'react-router-dom';
import {api,inv} from '../../api/client';
import {Alert,Download,Field,Heading,Image,Loading,useAction} from '../../components/UI';
import {useLocale} from '../../i18n/locale';
import {VideoRenderPanel} from '../cinematic/VideoRenderPanel';
import {whatsappUrl} from '../messaging/InvitationMessaging';
import {CoupleStep,DesignStep,EventsStep,PersonalizeStep} from './StudioSteps';
import {DesignPersonalization} from './DesignPersonalization';
import {billingApi,type Feature} from '../billing/billingApi';
import {ProjectPurchase} from '../billing/Payments';
import {steps,studioApi,studioPath,type Draft,type Payload,type Reviewed,type Step} from './studioApi';
import {useStudioDraft} from './useStudioDraft';

export function StudioEntry(){
  const {language,t}=useLocale();
  const create=useAction();
  const discard=useAction();
  const navigate=useNavigate();
  const [params]=useSearchParams();
  const cache=useQueryClient();
  const [page,setPage]=useState(0);
  const drafts=useQuery({queryKey:['studio-drafts',page],queryFn:({signal})=>studioApi.list(page,signal)});
  return <>
    <Heading eyebrow={t('studio.workspace')} title={t('studio.title')}/>
    <section className="panel studio-entry">
      <div><h2>{t('studio.entryTitle')}</h2><p>{t('studio.entryHelp')}</p></div>
      <div className="actions">
        <button type="button" className="button" disabled={create.pending} onClick={()=>void create.run(async()=>{
          const draft=await studioApi.create();
          const cardCode=params.get('template');
          if(cardCode) {
            const catalog=await cache.fetchQuery({queryKey:['templates'],queryFn:api.templates});
            const selection=catalog.find(card=>card.templateCode===cardCode);
            if(selection) {
              await studioApi.save(draft.id,draft.revision,'design',{...draft.payload,cardTemplate:selection.templateCode,
                cardLanguage:params.get('language')==='hi'?'hi':'en',
                videoTemplate:selection.family?.cinematicCode??null,videoVersion:selection.family?.cinematicVersion??null});
            }
          }
          void cache.invalidateQueries({queryKey:['studio-drafts']});
          navigate(studioPath(draft.id,'design'));
        })}>{t('studio.new')}</button>
        <Link to="/invitations/new">{t('studio.legacy')}</Link>
      </div>
      <Alert error={create.error}/>
    </section>
    <section aria-labelledby="studio-drafts">
      <h2 id="studio-drafts">{t('studio.drafts')}</h2>
      {drafts.isPending&&<Loading/>}
      <Alert error={drafts.error||discard.error}/>
      {drafts.data?.drafts.length===0&&<p>{t('studio.noDrafts')}</p>}
      <ul className="studio-drafts">
        {drafts.data?.drafts.map(item=><li className="panel" key={item.id}>
          <strong>{t(`studio.${item.format}`)}</strong>
          <span>{new Date(item.updatedAt).toLocaleString(language,{dateStyle:'medium',timeStyle:'short'})}</span>
          <Link to={studioPath(item.id,item.status==='DRAFT'?item.step:'generation')}>
            {item.status==='DRAFT'?t('studio.resume'):t('studio.generation')}
          </Link>
          {item.status==='DRAFT'&&<button type="button" disabled={discard.pending} onClick={()=>{
            if(!window.confirm(t('studio.confirmDiscard')))return;
            void discard.run(async()=>{
              const draft=await studioApi.get(item.id);
              await studioApi.discard(item.id,draft.revision);
              cache.removeQueries({queryKey:['studio-unsaved',item.id]});
              await cache.invalidateQueries({queryKey:['studio-drafts']});
            });
          }}>{t('studio.discard')}</button>}
        </li>)}
      </ul>
      {(page>0||drafts.data?.hasMore)&&<div className="actions">
        <button type="button" disabled={!page} onClick={()=>setPage(page-1)}>{t('ui.previous')}</button>
        <button type="button" disabled={!drafts.data?.hasMore} onClick={()=>setPage(page+1)}>{t('ui.next')}</button>
      </div>}
    </section>
  </>;
}

export function InvitationStudioPage(){
  const {draftId='',step='design'}=useParams();
  const {t}=useLocale();
  const idValid=/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(draftId);
  const query=useQuery({queryKey:['studio-draft',draftId],enabled:idValid,staleTime:0,gcTime:0,
    queryFn:({signal})=>studioApi.get(draftId,signal)});
  if(!idValid)return <Alert error={t('ui.thisItemIsUnavailableOrYouDoNot')}/>;
  if(query.isPending||(query.isFetching&&!query.isFetchedAfterMount))return <Loading/>;
  if(query.isError)return <Alert error={query.error}/>;
  return <Wizard key={draftId} initial={query.data} requestedStep={step}/>;
}

function Wizard({initial,requestedStep}:{initial:Draft;requestedStep:string}){
  const {t}=useLocale();
  const navigate=useNavigate();
  const cache=useQueryClient();
  const data=useStudioDraft(initial);
  const {draft,payload,flush,accept,hasUnsaved}=data;
  const action=useAction();
  const [recoverable,setRecoverable]=useState(()=>initial.status==='DRAFT'
    ?cache.getQueryData<Payload>(['studio-unsaved',initial.id]):undefined);
  const [review,setReview]=useState<Reviewed|null>(null);
  const [caption,setCaption]=useState<Pick<Reviewed,'caption'|'hashtags'>|null>(null);
  const controller=useRef<AbortController|null>(null);
  const form=useRef<HTMLFormElement|null>(null);
  const step=steps.find(item=>item===requestedStep);
  const current=step?steps.indexOf(step):-1;
  const billing=useQuery({queryKey:['billing-access',draft.id],queryFn:()=>billingApi.project(draft.id),
    enabled:step==='review'&&draft.status==='DRAFT',staleTime:0});
  const catalog=useQuery({queryKey:['templates'],queryFn:api.templates,enabled:step==='review'&&!!billing.data?.access.purchaseRequired});
  const required:Feature[]=['CARD'];
  if(payload.format==='BOTH')required.push('VIDEO');
  if(catalog.data?.some(template=>template.templateCode===payload.cardTemplate&&template.family))required.push('PREMIUM');
  if(payload.personalization)required.push('PERSONALIZE');
  const canSubmit=!!billing.data&&(!billing.data.access.purchaseRequired||
    !!catalog.data&&required.every(feature=>billing.data.access.features.includes(feature)));

  useEffect(()=>()=>controller.current?.abort(),[requestedStep]);
  useEffect(()=>{
    if((data.state==='saved' && !recoverable)||draft.status!=='DRAFT')
      cache.removeQueries({queryKey:['studio-unsaved',draft.id]});
  },[cache,data.state,draft.id,draft.status,recoverable]);

  useEffect(()=>{
    const saveBeforeLeaving=(event:MouseEvent)=>{
      if(event.defaultPrevented||event.button!==0||event.metaKey||event.ctrlKey||event.shiftKey||event.altKey
          ||!hasUnsaved()) return;
      const link=event.target instanceof Element?event.target.closest('a[href]'):null;
      if(!(link instanceof HTMLAnchorElement)||link.origin!==location.origin||link.hash||link.target
          ||link.pathname.startsWith(studioPath(draft.id,'design').replace(/design$/,'')))return;
      event.preventDefault();
      void flush(step,true).then(()=>navigate(link.pathname+link.search)).catch(()=>{});
    };
    document.addEventListener('click',saveBeforeLeaving,true);
    return ()=>document.removeEventListener('click',saveBeforeLeaving,true);
  },[hasUnsaved,draft.id,flush,navigate,step]);

  function invalidateLists(){void cache.invalidateQueries({queryKey:['studio-drafts']});}
  function change(value:Payload){
    controller.current?.abort();
    setReview(null);
    setCaption(null);
    action.clearError();
    cache.setQueryData(['studio-unsaved',draft.id],value);
    data.change(value);
  }
  function go(next:Step){
    if(steps.indexOf(next)>current&&!form.current?.reportValidity())return;
    void action.run(async()=>{
      await flush(next,true);
      invalidateLists();
      navigate(studioPath(draft.id,next));
    });
  }
  function requestReview(){
    controller.current?.abort();
    const next=new AbortController();
    controller.current=next;
    setReview(null);
    void action.run(async()=>{
      const saved=await flush('review',true);
      const result=await studioApi.review(draft.id,saved.revision,next.signal);
      if(!next.signal.aborted)setReview(result);
    });
  }
  function requestCaption(){
    controller.current?.abort();
    const next=new AbortController();
    controller.current=next;
    void action.run(async()=>{
      const saved=await flush('personalize',true);
      const value=await studioApi.caption(draft.id,saved.revision,next.signal);
      if(!next.signal.aborted)setCaption(value);
    });
  }
  function submit(){
    if(!review)return;
    void action.run(async()=>{
      const saved=await flush('review',true);
      if(saved.revision!==review.revision){setReview(null);return;}
      if(!window.confirm(t('studio.confirmGeneration',{format:t(`studio.${saved.payload.format}`)})))return;
      try {
        const result=await studioApi.finalize(saved.id,saved.revision,review.fingerprint);
        accept(result,true);
        invalidateLists();
      } catch(problem) {
        const latest=await studioApi.get(saved.id);
        if(latest.status!=='DRAFT'){accept(latest,true);invalidateLists();}
        throw problem;
      }
    });
  }
  function resume(){
    void action.run(async()=>{
      accept(await studioApi.resume(draft.id),true);
      invalidateLists();
    });
  }

  if(draft.status!=='DRAFT'&&requestedStep!=='generation')return <Navigate replace to={studioPath(draft.id,'generation')}/>;
  if(draft.status==='DRAFT'&&!step)return <Navigate replace to={studioPath(draft.id,draft.step)}/>;
  return <>
    <Heading eyebrow={t('studio.workspace')} title={t('studio.title')}/>
    {draft.status==='DRAFT'&&step?<>
      <nav aria-label={t('studio.steps')} className="studio-stepper">
        {steps.map((item,index)=><Link key={item} to={studioPath(draft.id,item)}
          aria-current={step===item?'step':undefined} onClick={e=>{e.preventDefault();if(!action.pending)go(item);}}>
          <span>{index+1}</span>{t(`studio.${item}`)}
        </Link>)}
      </nav>
      <section className="panel studio-wizard">
        <header className="studio-step-heading"><h2>{t(`studio.${step}`)}</h2>
          <span role="status">{t(`studio.save.${data.state}`)}</span>
        </header>
        <Alert error={data.error||action.error}/>
        {action.pending&&<Loading/>}
        {recoverable&&<div className="notice">
          <p>{t('studio.unsavedReturn')}</p>
          <div className="actions">
            <button type="button" onClick={()=>{change(recoverable);setRecoverable(undefined);}}>{t('studio.reapply')}</button>
            <button type="button" onClick={()=>setRecoverable(undefined)}>{t('studio.reload')}</button>
          </div>
        </div>}
        {data.state==='conflict'&&<div className="actions">
          <button type="button" onClick={()=>void data.resolveConflict(false)}>{t('studio.reload')}</button>
          <button type="button" onClick={()=>void data.resolveConflict(true)}>{t('studio.reapply')}</button>
        </div>}
        {data.state==='failure'&&<button type="button" onClick={()=>void flush(step,true).catch(()=>{})}>{t('studio.retry')}</button>}
        <form ref={form} onSubmit={e=>{e.preventDefault();if(current<steps.length-1)go(steps[current+1]);}}>
          <fieldset disabled={action.pending} className="studio-step-fields">
            {step==='design'&&<DesignStep value={payload} onChange={change}/>}
            {step==='couple'&&<CoupleStep value={payload} onChange={change}/>}
            {step==='events'&&<EventsStep value={payload} onChange={change}/>}
            {step==='personalize'&&<>
              <DesignPersonalization id={draft.id} value={payload} onChange={change} save={()=>flush('personalize',true)}/>
              <PersonalizeStep value={payload} onChange={change}/>
              <button type="button" onClick={requestCaption}>{t('studio.previewCaption')}</button>
              {caption&&<>
                <p className="studio-caption">{caption.caption}</p>
                <div className="actions">{caption.hashtags.map(tag=><button key={tag} type="button"
                  onClick={()=>change({...payload,hashtag:tag})}>{tag}</button>)}</div>
              </>}
            </>}
            {step==='review'&&<>
              <Alert error={billing.error||catalog.error}/>
              <ReviewStep id={draft.id} value={payload} result={review} requestReview={requestReview}
                chooseHashtag={hashtag=>change({...payload,hashtag})} submit={submit} canSubmit={canSubmit}/>
              {review&&billing.data?.access.purchaseRequired&&catalog.data&&!canSubmit&&
                <ProjectPurchase access={billing.data} required={required} draft={draft.id}
                  save={async()=> (await flush('review',true)).revision}/>}
            </>}
          </fieldset>
          <div className="actions studio-footer">
            {current>0&&<button type="button" disabled={action.pending} onClick={()=>go(steps[current-1])}>{t('studio.back')}</button>}
            {step!=='review'&&<button type="submit" className="button" disabled={action.pending}>{t('studio.next')}</button>}
            <button type="button" disabled={action.pending} onClick={()=>void action.run(async()=>{
              await flush(step,true);invalidateLists();navigate('/invitations/new/studio');
            })}>{t('studio.saveExit')}</button>
          </div>
        </form>
      </section>
    </>:<Generation draft={draft} pending={action.pending} error={action.error} resume={resume}/>}
  </>;
}

function ReviewStep({id,value,result,requestReview,chooseHashtag,submit,canSubmit}:{
  id:string;value:Payload;result:Reviewed|null;requestReview:()=>void;chooseHashtag:(hashtag:string)=>void;submit:()=>void;canSubmit:boolean;
}){
  const {t}=useLocale();
  const [scene,setScene]=useState('');
  const active=result?.storyboard?.scenes.find(item=>item.sceneKey===scene)??result?.storyboard?.scenes[0];
  return <div className="studio-layout studio-review">
    <div>
      <dl>
        <dt>{t('studio.output')}</dt><dd>{t(`studio.${value.format}`)}</dd>
        <dt>{t('invitation.create.design')}</dt><dd>{[value.cardTemplate,value.format==='BOTH'&&value.videoTemplate].filter(Boolean).join(' · ')}</dd>
        <dt>{t('studio.couple')}</dt><dd>{[value.bride,value.groom].filter(Boolean).join(' & ')}</dd>
        <dt>{t('invitation.create.weddingDate')}</dt><dd>{[value.date,value.venue,value.city].filter(Boolean).join(' · ')}</dd>
        <dt>{t('invitation.create.cardLanguage')}</dt><dd lang={value.cardLanguage}>{value.cardLanguage==='hi'?'हिन्दी':'English'}</dd>
        <dt>{t('studio.events')}</dt><dd>{value.events.length?<ol>{value.events.map(event=><li key={event.id}>
          <strong>{event.title}</strong> · {t(`ceremony.${event.type}`)}
          <div>{[event.date,event.start,event.end,event.venue,event.city].filter(Boolean).join(' · ')}</div>
        </li>)}</ol>:t('studio.primaryOnly')}</dd>
        {value.hashtag&&<><dt>{t('messaging.hashtag')}</dt><dd>{value.hashtag}</dd></>}
        {value.format==='BOTH'&&<>
          <dt>{t('cinematic.language')}</dt><dd lang={value.sceneLanguage}>{value.sceneLanguage==='hi'?'हिन्दी':'English'}</dd>
          <dt>{t('video.music')}</dt><dd>{value.music==='PALACE_DUSK_V1'?'Palace Dusk':t('video.silent')}</dd>
          {value.closing&&<><dt>{t('cinematic.closing')}</dt><dd>{value.closing}</dd></>}
        </>}
      </dl>
      <button type="button" onClick={requestReview}>{t('studio.preview')}</button>
      {result&&<>
        <h3>{t('messaging.caption')}</h3><p className="studio-caption" lang={value.captionLanguage}>{result.caption}</p>
        <div className="actions">{result.hashtags.map(tag=><button key={tag} type="button" onClick={()=>chooseHashtag(tag)}>{tag}</button>)}</div>
        {result.storyboard&&<p>{t('studio.duration',{seconds:result.storyboard.totalDurationMs/1000})}</p>}
        {result.storyboard?.warnings.includes('UNSUPPORTED_GLYPHS')&&<p>{t('studio.glyphs')}</p>}
        {value.format==='BOTH'&&!result.rendererAvailable&&<p className="notice">{t('studio.videoUnavailable')}</p>}
        <p>{t('studio.reviewHelp')}</p>
        <button type="button" className="button" disabled={!canSubmit||(value.format==='BOTH'&&!result.rendererAvailable)}
          onClick={submit}>{t('studio.generate')}</button>
      </>}
    </div>
    {result&&<aside className="studio-previews">
      <Image auth path={studioApi.image(id,result.fingerprint)} alt={t('studio.cardPreview')}/>
      {result.storyboard&&active&&<>
        <Field label={t('studio.scene')}><select value={active.sceneKey} onChange={e=>setScene(e.target.value)}>
          {result.storyboard.scenes.map(item=><option key={item.sceneKey} value={item.sceneKey}>{item.title}</option>)}
        </select></Field>
        <Image auth path={studioApi.image(id,result.fingerprint,active.sceneKey)} alt={t('studio.scene')}/>
      </>}
    </aside>}
  </div>;
}

function Generation({draft:initial,pending,error,resume}:{draft:Draft;pending:boolean;error:unknown;resume:()=>void}){
  const {t}=useLocale();
  const status=useQuery({queryKey:['studio-operation',initial.id],enabled:initial.status==='SUBMITTING',
    queryFn:({signal})=>studioApi.operation(initial.id,signal),
    refetchInterval:query=>query.state.data?.status==='SUBMITTED'||query.state.error
      ||Date.now()-Date.parse(initial.updatedAt)>120000?false:5000});
  const draft=status.data&&initial.status==='SUBMITTING'
    &&Date.parse(status.data.updatedAt)>=Date.parse(initial.updatedAt)?status.data:initial;
  const id=draft.invitationId===null?null:String(draft.invitationId);
  return <section className="panel studio-wizard">
    <h2>{t('studio.generation')}</h2>
    <p role="status">{id?t('studio.cardReady'):t('studio.cardPending')}</p>
    {draft.payload.format==='BOTH'&&!draft.videoJobId&&<p role="status">{t('studio.videoPending')}</p>}
    <Alert error={error}/>
    {draft.status==='SUBMITTING'&&<button type="button" disabled={pending} onClick={resume}>{t('studio.continueGeneration')}</button>}
    {id&&<StudioDownloads id={id} draft={draft}/>}
  </section>;
}

function StudioDownloads({id,draft}:{id:string;draft:Draft}){
  const {t}=useLocale();
  const message=useQuery({queryKey:['invitation-message',id,draft.payload.captionLanguage],
    queryFn:()=>api.invitationMessage(id,draft.payload.captionLanguage)});
  return <>
    <div className="actions">
      <Download path={inv(id)+'/image'} label={t('ui.downloadPng')}/>
      <Download path={inv(id)+'/pdf'} label={t('ui.downloadPdf')}/>
      <Link to={'/invitations/'+id}>{t('studio.openInvitation')}</Link>
      {draft.payload.format==='BOTH'&&<Link to={'/invitations/'+id+'/cinematic'}>{t('invitation.cinematicStudio')}</Link>}
    </div>
    {draft.videoJobId&&<VideoRenderPanel id={id} draft={null} reloadStoryboard={()=>{}} resultOnly/>}
    {message.data&&<div>
      <a href={whatsappUrl(message.data.shareText)} rel="noopener noreferrer" target="_blank">{t('messaging.whatsapp')}</a>
      <p>{t('studio.whatsapp')}</p>
    </div>}
  </>;
}
