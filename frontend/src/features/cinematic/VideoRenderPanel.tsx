import {useEffect,useRef,useState} from 'react';
import {useQuery,useQueryClient} from '@tanstack/react-query';
import {api,ApiError} from '../../api/client';
import {Alert,Field,Loading,Submit,useAction} from '../../components/UI';
import {useLocale} from '../../i18n/locale';
import type {Storyboard,StoryboardOptions,VideoJob,VideoSubmit} from '../../types/api';

type Draft = {story:Storyboard;options:StoryboardOptions};
const active=(job:VideoJob)=>job.status==='QUEUED' || job.status==='RUNNING';

export function VideoRenderPanel({id,draft,reloadStoryboard,resultOnly=false}:{
  id:string;draft:Draft|null;reloadStoryboard:()=>void;resultOnly?:boolean;
}) {
  const {language,t}=useLocale();
  const cache=useQueryClient();
  const [page,setPage]=useState(0);
  const [track,setTrack]=useState('');
  const [player,setPlayer]=useState<VideoJob|null>(null);
  const submission=useAction();
  const intent=useRef<{body:string;key:string}|null>(null);
  const history=useQuery({
    queryKey:['video-history',id,page],
    queryFn:({signal})=>api.videoHistory(id,page,signal),
    refetchOnMount:'always',
    refetchIntervalInBackground:false,
    refetchInterval:query=>{
      const jobs=query.state.data?.jobs.filter(active) ?? [];
      if (!jobs.length) return false;
      const oldest=Math.min(...jobs.map(job=>Date.parse(job.createdAt)));
      const age=Date.now()-oldest;
      return age>120000?10000:age>30000?5000:2000;
    },
  });
  const tracks=useQuery({queryKey:['video-music'],queryFn:({signal})=>api.videoMusic(signal),enabled:!!draft});
  const stale=submission.error instanceof ApiError && submission.error.status===409;
  const refresh=()=>void cache.invalidateQueries({queryKey:['video-history',id]});

  function submit() {
    if(!draft) return;
    const body:VideoSubmit={options:draft.options,snapshotFingerprint:draft.story.snapshotFingerprint,musicCode:track||null};
    const encoded=JSON.stringify(body);
    if(intent.current?.body!==encoded) intent.current={body:encoded,key:crypto.randomUUID()};
    const key=intent.current.key;
    void submission.run(async()=>{
      await api.submitVideo(id,body,key);
      intent.current=null;
      setPage(0);
      refresh();
    });
  }

  function cancel(job:VideoJob) {
    void submission.run(async()=>{
      await api.cancelVideo(id,job.id);
      refresh();
    });
  }

  const date=new Intl.DateTimeFormat(language,{dateStyle:'medium',timeStyle:'short'});
  return <section className="video-jobs" aria-labelledby="video-heading">
    <h3 id="video-heading">{t('video.title')}</h3>
    {!draft && !resultOnly && <p className="muted">{t('video.requires')}</p>}
    {history.data && !history.data.rendererAvailable && <p className="muted">{t('video.unavailable')}</p>}
    {draft && history.data?.rendererAvailable && <form onSubmit={event=>{event.preventDefault();submit();}}>
      <Field label={t('video.music')}>
        <select value={track} onChange={event=>setTrack(event.target.value)}>
          <option value="">{t('video.silent')}</option>
          {tracks.data?.map(item=><option value={item.code} key={item.code}>{item.name} · {item.license}</option>)}
        </select>
      </Field>
      <Alert error={tracks.error}/>
      <Submit busy={submission.pending}>{t('video.render')}</Submit>
    </form>}
    <Alert error={submission.error || history.error}/>
    {stale && draft && <div className="actions">
      <small>{t('video.stale')}</small>
      <button type="button" onClick={()=>{submission.clearError();reloadStoryboard();}}>{t('cinematic.reload')}</button>
    </div>}
    {history.isPending && <Loading/>}
    {history.data && <ul className="video-history" aria-label={t('video.history')}>
      {history.data.jobs.map(job=><li key={job.id}>
        <div className="video-job-summary">
          <strong>{t(`video.${job.status}`)}</strong>
          <time dateTime={job.createdAt}>{date.format(new Date(job.createdAt))}</time>
        </div>
        {active(job) && <div>
          <p className="muted" role="status">{t(`video.${job.phase}`)}
            {job.attempts>0 && <> · {t('video.attempt',{number:job.attempts})}</>}</p>
          <progress aria-label={t(`video.${job.phase}`)} max={100} value={job.progress}/>
          {job.cancelRequested ? <p className="muted">{t('video.cancelling')}</p>
            : <button type="button" disabled={submission.pending} onClick={()=>cancel(job)}>{t('video.cancel')}</button>}
        </div>}
        {job.failureCode && <Alert error={t(`video.${job.failureCode}`,{scene:job.failureScene??''})}/>}
        {job.retryable && <small>{t('video.retrying')}</small>}
        {job.video && <div className="actions">
          <button type="button" onClick={()=>setPlayer(job)}>{t('video.play')}</button>
          <VideoFileAction id={id} job={job}/>
        </div>}
      </li>)}
      {!history.data.jobs.length && <li><p className="muted">{t('video.none')}</p></li>}
    </ul>}
    <div className="actions">
      {page>0 && <button type="button" onClick={()=>setPage(page-1)}>{t('ui.previous')}</button>}
      {history.data?.hasMore && <button type="button" onClick={()=>setPage(page+1)}>{t('ui.next')}</button>}
      <button type="button" disabled={history.isFetching} onClick={()=>void history.refetch()}>{t('video.refresh')}</button>
    </div>
    {player && <VideoPlayer key={player.id} id={id} job={player}/>}
    {history.data?.jobs.some(job=>job.video) && <p className="muted">{t('video.manual')}</p>}
  </section>;
}

function VideoPlayer({id,job}:{id:string;job:VideoJob}) {
  const {t}=useLocale();
  const [retry,setRetry]=useState(0);
  const [result,setResult]=useState<{retry:number;url?:string;error?:unknown}>();
  const length=job.video?.byteCount;
  useEffect(()=>{
    if(!length) return;
    const request=new AbortController();
    let object='';
    void api.videoFile(id,job.id,false,length,request.signal).then(file=>{
      if(request.signal.aborted) return;
      object=URL.createObjectURL(file);
      setResult({retry,url:object});
    }).catch(error=>{
      if(!request.signal.aborted) setResult({retry,error});
    });
    return ()=>{request.abort();if(object) URL.revokeObjectURL(object);};
  },[id,job.id,length,retry]);
  const visible=result?.retry===retry?result:undefined;
  return <div>
    <p className="muted">{t('video.fetchHelp')}</p>
    {visible?.url && <video className="video-playback" src={visible.url} controls playsInline preload="metadata"
      aria-label={t('video.play')}/>}
    {!visible && <Loading/>}
    {visible?.error!==undefined && <>
      <Alert error={visible.error}/>
      <button type="button" onClick={()=>setRetry(value=>value+1)}>{t('video.play')}</button>
    </>}
  </div>;
}

function VideoFileAction({id,job}:{id:string;job:VideoJob}) {
  const {t}=useLocale();
  const action=useAction();
  const controller=useRef<AbortController|null>(null);
  useEffect(()=>()=>controller.current?.abort(),[]);

  function load() {
    const length=job.video?.byteCount;
    if(!length) return;
    void action.run(async()=>{
      const request=new AbortController();
      controller.current=request;
      try {
        const file=await api.videoFile(id,job.id,true,length,request.signal);
        if(request.signal.aborted) return;
        const object=URL.createObjectURL(file);
        const anchor=document.createElement('a');
        anchor.href=object;
        anchor.download='invitemagic-video.mp4';
        document.body.append(anchor);
        anchor.click();
        anchor.remove();
        window.setTimeout(()=>URL.revokeObjectURL(object),1000);
      } finally {
        if(controller.current===request) controller.current=null;
      }
    });
  }

  return <div>
    <button type="button" disabled={action.pending} onClick={load}>
      {t(action.pending?'ui.pleaseWait':'video.download')}
    </button>
    <Alert error={action.error}/>
  </div>;
}
