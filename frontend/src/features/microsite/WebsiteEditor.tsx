import {useEffect,useRef,useState,type ReactNode} from 'react';
import {useInfiniteQuery,useQuery,useQueryClient} from '@tanstack/react-query';
import {Link,useOutletContext} from 'react-router-dom';
import {api} from '../../api/client';
import {Alert,Field,Input,Loading,Notice,useAction} from '../../components/UI';
import {useLocale,type Language} from '../../i18n/locale';
import type {Invitation} from '../../types/api';
import {themes,websiteApi,websiteUnsavedKey,type Theme,type WebsiteDraft,type WebsitePreview,type WebsiteState} from './micrositeApi';
import {themeNames,WeddingWebsite,weddingDate} from './WeddingWebsite';

function Toggle({on,update,children,disabled=false}:{on:boolean;update:(value:boolean)=>void;children:ReactNode;disabled?:boolean}) {
  return <label className="website-toggle"><input type="checkbox" checked={on} disabled={disabled}
    onChange={e=>update(e.target.checked)}/><span>{children}</span></label>;
}

function initial(site:WebsiteState,invitation:Invitation):WebsiteDraft {
  const suffix=invitation.templateCode.replace(/_CARD$/,'') as Theme;
  return site.draft??{
    slug:site.suggestedSlug,theme:themes.includes(suffix)?suffix:'ROYAL_PALACE',locale:invitation.language??'en',
    names:false,date:false,venue:false,mapUrl:null,ceremonies:[],ceremonyVenues:false,ceremonyDirections:false,
    story:null,closing:null,hashtag:null,countdownTime:null,countdownZone:null,card:false,videoJob:null,rsvp:false,
  };
}

export function InvitationWebsite() {
  const {id,invitation}=useOutletContext<{id:string;invitation:Invitation}>();
  const query=useQuery({queryKey:['wedding-website',id],queryFn:({signal})=>websiteApi.state(id,signal),gcTime:0,staleTime:0});
  if(!query.data)return query.isError?<Alert error={query.error}/>:<Loading/>;
  return <WebsiteEditor key={id} id={id} invitation={invitation} site={query.data}/>;
}

type Changes = {version:number; draft:WebsiteDraft};

function WebsiteEditor({id,site,invitation}:{id:string;site:WebsiteState;invitation:Invitation}) {
  const {t,language}=useLocale();
  const cache=useQueryClient();
  const savedKey=['wedding-website',id];
  const unsavedKey=[websiteUnsavedKey,id];
  const [changes,setChanges]=useState(()=>cache.getQueryData<Changes>(unsavedKey));
  const [review,setReview]=useState<{version:number; preview:WebsitePreview}|null>(null);
  const [consent,setConsent]=useState(false);
  const pendingKey=useRef<string|null>(null);
  const reviewHeading=useRef<HTMLHeadingElement>(null);
  const action=useAction();
  const copy=useAction();
  const draft=changes?.draft??initial(site,invitation);
  const schedule=useQuery({queryKey:['ceremonies',id],queryFn:({signal})=>api.ceremonySchedule(id,signal),staleTime:0});
  const movies=useInfiniteQuery({queryKey:['wedding-website-videos',id],initialPageParam:0,
    queryFn:({pageParam,signal})=>api.videoHistory(id,pageParam,signal),getNextPageParam:(last,pages)=>last.hasMore?pages.length:undefined});
  const completed=movies.data?.pages.flatMap(page=>page.jobs.filter(job=>job.status==='COMPLETED'&&job.video))??[];
  const locale=language==='hi'?'hi-IN':'en-IN';
  const displayDate=(value:string)=>new Date(value).toLocaleString(locale,{dateStyle:'medium',timeStyle:'short'});
  const dirty=Boolean(changes);
  const active=Boolean(site.publishedAt);
  const preview=review?.version===site.version?review.preview:null;

  useEffect(()=>{if(review)reviewHeading.current?.focus();},[review]);

  function edit(values:Partial<WebsiteDraft>) {
    const next={version:changes?.version??site.version,draft:{...draft,...values}};
    cache.setQueryData(unsavedKey,next);
    setChanges(next);
    setReview(null);
    setConsent(false);
  }

  function apply(next:WebsiteState,clearEdits:boolean) {
    if(clearEdits){cache.removeQueries({queryKey:unsavedKey,exact:true});setChanges(undefined);}
    cache.setQueryData(savedKey,next);
    setReview(null);
    setConsent(false);
  }

  return <section className="website-editor">
    <div className="website-editor-heading">
      <div><h2>{t('website.tab')}</h2><p>{t('website.visibility')}</p></div>
      <div className="website-status"><span className="badge">{t(active?'website.live':'website.draft')}</span>
        {site.publishedAt&&<small>{t('website.liveAt',{date:displayDate(site.publishedAt)})}</small>}</div>
    </div>
    <div className="website-editor-layout">
      <form onSubmit={event=>{event.preventDefault();void action.run(()=>websiteApi.save(id,changes?.version??site.version,draft),
        next=>{apply(next,true);action.setMessage(t('website.saved'));});}}>
        <fieldset disabled={action.pending}>
          <section className="panel website-edit-section">
            <h3>{t('website.appearance')}</h3>
            <Input label={t('website.address')} value={draft.slug} onChange={e=>edit({slug:e.target.value})}
              required readOnly={site.slugLocked} maxLength={64} minLength={3} pattern="[a-z0-9]+(?:-[a-z0-9]+)*"/>
            <small>{t('website.addressHelp')}</small>
            <fieldset className="website-themes"><legend>{t('website.theme')}</legend>
              {themes.map(theme=><label key={theme} className={`wedding-page wedding-${theme.toLowerCase()}`}>
                <input type="radio" name="website-theme" checked={theme===draft.theme} onChange={()=>edit({theme})}/>
                {t(themeNames[theme])}
              </label>)}
            </fieldset>
            <Field label={t('website.language')}><select value={draft.locale} onChange={e=>edit({locale:e.target.value as Language})}>
              <option value="en" lang="en">English</option><option value="hi" lang="hi">हिन्दी</option>
            </select></Field>
          </section>
          <section className="panel website-edit-section">
            <h3>{t('website.details')}</h3>
            <Toggle on={draft.names} update={names=>edit({names})}>{t('website.showNames')}</Toggle>
            <Toggle on={draft.date} update={date=>edit({date,...(!date?{countdownTime:null,countdownZone:null}:{})})}>{t('website.showDate')}</Toggle>
            <Toggle on={draft.venue} update={venue=>edit({venue,...(!venue?{mapUrl:null}:{})})}>{t('website.showVenue')}</Toggle>
            {draft.venue&&<Input label={t('website.map')} type="url" value={draft.mapUrl??''} maxLength={2048}
              onChange={e=>edit({mapUrl:e.target.value||null})}/>}
            {draft.date&&<><div className="form-grid">
              <Input label={t('website.countdownTime')} type="time" value={draft.countdownTime??''} onChange={e=>edit({countdownTime:e.target.value||null,
                countdownZone:e.target.value?(draft.countdownZone??'Asia/Kolkata'):null})}/>
              {draft.countdownTime&&<Input label={t('website.zone')} value={draft.countdownZone??''} maxLength={80} required
                onChange={e=>edit({countdownZone:e.target.value})}/>}
            </div><small>{t('website.zoneHelp')}</small></>}
            <Field label={t('website.storyField')}><textarea value={draft.story??''} rows={5} maxLength={2000}
              onChange={e=>edit({story:e.target.value||null})}/></Field>
            <Input label={t('website.closing')} value={draft.closing??''} maxLength={150} onChange={e=>edit({closing:e.target.value||null})}/>
            <Input label={t('website.hashtag')} value={draft.hashtag??''} maxLength={80} onChange={e=>edit({hashtag:e.target.value||null})}/>
          </section>
          <section className="panel website-edit-section">
            <h3>{t('website.schedule')}</h3><p>{t('website.eventsHelp')}</p><Alert error={schedule.error}/>
            {schedule.isPending&&<Loading/>}
            {schedule.data?.ceremonies.length===0&&<p>{t('website.noEvents')}</p>}
            {schedule.data?.ceremonies.map(event=><Toggle key={event.id} on={draft.ceremonies.includes(event.id)}
              update={checked=>edit({ceremonies:checked?[...draft.ceremonies,event.id]:draft.ceremonies.filter(value=>value!==event.id)})}>
              <strong>{event.title}</strong> · {weddingDate(event.ceremonyDate,language)}</Toggle>)}
            {schedule.data&&draft.ceremonies.some(value=>!schedule.data.ceremonies.some(event=>event.id===value))&&
              <button type="button" onClick={()=>edit({ceremonies:draft.ceremonies.filter(value=>schedule.data.ceremonies.some(event=>event.id===value))})}>
                {t('website.updateSchedule')}
              </button>}
            {draft.ceremonies.length>0&&<><Toggle on={draft.ceremonyVenues} update={ceremonyVenues=>edit({ceremonyVenues,
              ...(!ceremonyVenues?{ceremonyDirections:false}:{})})}>{t('website.eventVenues')}</Toggle>
              {draft.ceremonyVenues&&<Toggle on={draft.ceremonyDirections} update={ceremonyDirections=>edit({ceremonyDirections})}>{t('website.eventDirections')}</Toggle>}</>}
          </section>
          <section className="panel website-edit-section">
            <h3>{t('website.media')}</h3><p>{t('website.mediaConsent')}</p>
            <Toggle on={draft.card} disabled={!site.cardReady&&!draft.card} update={card=>edit({card})}>{t('website.showCard')}</Toggle>
            {!site.cardReady&&<small>{t('website.cardUnavailable')}</small>}
            <Field label={t('website.videoChoice')}><select value={draft.videoJob??''} onChange={e=>edit({videoJob:e.target.value||null})}>
              <option value="">{t('website.noVideo')}</option>
              {draft.videoJob&&!completed.some(job=>job.id===draft.videoJob)&&<option value={draft.videoJob}>{t('website.selectedVideo')}</option>}
              {completed.map(job=><option key={job.id} value={job.id}>{t('website.videoOption',{date:displayDate(job.finishedAt??job.createdAt)})}</option>)}
            </select></Field>
            <div className="actions">
              {movies.hasNextPage&&<button type="button" disabled={movies.isFetching} onClick={()=>void movies.fetchNextPage()}>{t('website.moreVideos')}</button>}
              <button type="button" disabled={movies.isFetching} onClick={()=>void movies.refetch()}>{t('website.refreshVideos')}</button>
            </div><Alert error={movies.error}/>
            <Toggle on={draft.rsvp} update={rsvp=>edit({rsvp})}>{t('website.showRsvp')}</Toggle>
            <small>{t('website.rsvpHelp')}</small>
            <div className="actions"><Link to={`/invitations/${id}/guests`}>{t('ui.guestList')}</Link>
              <Link to={`/invitations/${id}/rsvps`}>{t('ui.rsvpSettings')}</Link></div>
          </section>
          <div className="website-save-bar">
            <button className="button" type="submit" disabled={!dirty}>{t('website.save')}</button>
            {dirty&&<span role="status">{t('website.unsaved')}</span>}
          </div>
        </fieldset>
      </form>
      <aside className="panel website-publication">
        <h3>{t('website.preview')}</h3><p>{t('website.previewNote')}</p>
        <Alert error={action.error||copy.error}/><Notice>{action.message||copy.message}</Notice>
        {dirty&&<small>{t('website.saveFirst')}</small>}
        <button type="button" disabled={!site.version||dirty||action.pending} onClick={()=>void action.run(()=>websiteApi.preview(id),result=>{
          pendingKey.current=crypto.randomUUID();setConsent(false);setReview({version:site.version,preview:result});
        })}>{t('website.preview')}</button>
        {active&&<div className="website-live-link">
          <a href={site.publicUrl??`/w/${site.draft?.slug}`} target="_blank" rel="noopener noreferrer">{t('website.open')} ↗</a>
          {site.publicUrl?<>
            <Input label={t('website.publicLink')} value={site.publicUrl} readOnly/>
            <div className="actions"><button type="button" onClick={()=>void copy.run(()=>navigator.clipboard.writeText(site.publicUrl!),
              ()=>copy.setMessage(t('website.copied')))}>{t('website.copy')}</button>
              <a href={`https://wa.me/?text=${encodeURIComponent(site.publicUrl)}`} target="_blank" rel="noopener noreferrer">{t('website.whatsapp')}</a></div>
          </>:<small>{t('website.originMissing')}</small>}
          <button className="danger" type="button" disabled={action.pending} onClick={()=>{
            if(window.confirm(t('website.confirmUnpublish')))void action.run(()=>websiteApi.revoke(id,site.version),next=>apply(next,false));
          }}>{t('website.unpublish')}</button>
        </div>}
        {action.error!=null&&<button type="button" disabled={action.pending} onClick={()=>{
          if(!dirty||window.confirm(t('website.confirmReload')))void action.run(()=>websiteApi.state(id),next=>apply(next,true));
        }}>{t('website.reload')}</button>}
      </aside>
    </div>
    {preview&&<section className="website-review">
      <h2 ref={reviewHeading} tabIndex={-1}>{t('website.preview')}</h2>
      <WeddingWebsite content={preview.content} media={{image:preview.privateImage,pdf:preview.privatePdf,video:preview.privateVideo}} preview/>
      <div className="panel website-approval"><Toggle on={consent} update={setConsent}>{t('website.approve')}</Toggle>
        <Alert error={action.error}/>
        <button type="button" className="button" disabled={!consent||action.pending||!preview.content.bride||!preview.content.groom||!preview.content.date}
          onClick={()=>void action.run(async()=>{
            await websiteApi.publish(id,site.version,preview.fingerprint,pendingKey.current!);
            return websiteApi.state(id);
          },next=>apply(next,true))}>{t(active?'website.republish':'website.publish')}</button></div>
    </section>}
  </section>;
}

export function GuestWebsiteLink({id,token}:{id:string;token:string}) {
  const {t}=useLocale();
  const action=useAction();
  const {data}=useQuery({queryKey:['wedding-website',id],queryFn:({signal})=>websiteApi.state(id,signal),gcTime:0,staleTime:0});
  if(!data?.publicUrl||!data.liveRsvp)return null;
  const url=new URL(data.publicUrl);
  url.hash=new URLSearchParams({guest:token}).toString();
  return <><button type="button" disabled={action.pending} onClick={()=>void action.run(()=>navigator.clipboard.writeText(url.href),
    ()=>action.setMessage(t('website.copied')))}>{t('website.copyGuest')}</button><Alert error={action.error}/><Notice>{action.message}</Notice></>;
}
