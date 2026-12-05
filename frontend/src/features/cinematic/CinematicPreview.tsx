import {useEffect,useRef,useState} from 'react';
import {useQuery} from '@tanstack/react-query';
import {api,ApiError} from '../../api/client';
import {Alert,Field,Input,Loading,Submit,useAction} from '../../components/UI';
import {useLocale,type Language} from '../../i18n/locale';
import type {CinematicTemplate,MessageLanguage,Storyboard,StoryboardOptions} from '../../types/api';

import {VideoRenderPanel} from './VideoRenderPanel';

type Generated = {story:Storyboard;options:StoryboardOptions};
type Frame = {url:string;error?:never} | {error:unknown;url?:never};
const pageSize = 4;
const templateKey=(template:CinematicTemplate)=>`${template.templateCode}/${template.templateVersion}`;

async function readFrame(id:string,key:string,options:StoryboardOptions,fingerprint:string,signal:AbortSignal) {
  try {
    return await api.cinematicFrame(id,key,options,fingerprint,signal);
  } catch(error) {
    if(!(error instanceof ApiError) || error.status!==429) throw error;
    await new Promise(resolve=>window.setTimeout(resolve,600));
    signal.throwIfAborted();
    return api.cinematicFrame(id,key,options,fingerprint,signal);
  }
}

export function CinematicPreview({id,eventId,cardLanguage}:{id:string;eventId:number;cardLanguage?:Language}) {
  const {language,t} = useLocale();
  const templates = useQuery({queryKey:['cinematic-templates'],queryFn:({signal})=>api.cinematicTemplates(signal)});
  const schedule = useQuery({queryKey:['ceremonies',eventId,id],queryFn:({signal})=>api.ceremonySchedule(id,signal)});
  const [code,setCode] = useState('');
  const [locale,setLocale] = useState<Language>(cardLanguage ?? language);
  const [selected,setSelected] = useState<number[]|undefined>();
  const [includeHashtag,setIncludeHashtag] = useState(false);
  const [messageLanguage,setMessageLanguage] = useState<MessageLanguage>();
  const [hashtag,setHashtag] = useState('');
  const [closing,setClosing] = useState('');
  const [validation,setValidation] = useState('');
  const [generated,setGenerated] = useState<Generated|null>(null);
  const action = useAction();
  const pending = useRef<AbortController|null>(null);
  const template = templates.data?.find(value=>templateKey(value)===code) ?? templates.data?.[0];
  const ceremonies = schedule.data?.ceremonies ?? [];

  useEffect(()=>()=>pending.current?.abort(),[]);

  function change(update:()=>void) {
    update();
    action.clearError();
    setValidation('');
    setGenerated(null);
  }

  function generate(options:StoryboardOptions) {
    setGenerated(null);
    void action.run(async()=>{
      const controller = new AbortController();
      pending.current = controller;
      try {
        const story = await api.storyboards(id,options,controller.signal);
        if (!controller.signal.aborted) setGenerated({story,options});
      } finally {
        if (pending.current===controller) pending.current=null;
      }
    });
  }

  return <section className="panel cinematic-panel" aria-labelledby="cinematic-title">
    <h2 id="cinematic-title">{t('cinematic.title')}</h2>
    <p>{t('cinematic.sceneStill')}</p>
    <p className="muted">{t('cinematic.draftLifecycle')}</p>
    <div className="cinematic-layout">
      <div>
        {(templates.isPending || schedule.isPending) && <Loading/>}
        <Alert error={templates.error || schedule.error || action.error || validation}/>
        {(templates.isError || schedule.isError) && <button type="button" onClick={()=>{
          void templates.refetch();
          void schedule.refetch();
        }}>{t('cinematic.optionsRetry')}</button>}
        {template && schedule.data && <form onSubmit={event=>{
          event.preventDefault();
          if (Array.from(closing.normalize('NFC').trim()).length>150) {
            setValidation(t('cinematic.closingError'));return;
          }
          generate({templateCode:template.templateCode,templateVersion:template.templateVersion,locale,
            ceremonyIds:selected,includeHashtag,messageLanguage:includeHashtag?messageLanguage:undefined,
            hashtagOverride:includeHashtag&&hashtag.trim()?hashtag:undefined,closingText:closing.trim()||undefined});
        }}>
          <fieldset disabled={action.pending}>
            <Field label={t('cinematic.template')}>
              <select value={templateKey(template)} onChange={event=>change(()=>setCode(event.target.value))}>
                {templates.data?.map(item=><option key={templateKey(item)} value={templateKey(item)}>
                  {item.displayNames[language]} · v{item.templateVersion}
                </option>)}
              </select>
            </Field>
            <Field label={t('cinematic.language')}>
              <select value={locale} onChange={event=>change(()=>setLocale(event.target.value as Language))}>
                {template.locales.map(value=><option key={value} value={value} lang={value}>
                  {value==='hi'?'हिन्दी':'English'}
                </option>)}
              </select>
            </Field>
            {template.ceremonySelection && <fieldset className="cinematic-ceremonies">
              <legend>{t('cinematic.schedule')}</legend>
              {ceremonies.length===0 ? <p className="muted">{t('cinematic.none')}</p> : <>
                <label><input type="checkbox" checked={selected===undefined} onChange={event=>
                  change(()=>setSelected(event.target.checked?undefined:[]))}/>{t('cinematic.all')}</label>
                {ceremonies.map(row=><label key={row.id}>
                  <input type="checkbox" checked={selected===undefined || selected.includes(row.id)}
                    onChange={event=>change(()=>{
                      const ids=selected ?? ceremonies.map(item=>item.id);
                      setSelected(event.target.checked?[...ids,row.id]:ids.filter(id=>id!==row.id));
                    })}/>{row.title}
                </label>)}
              </>}
            </fieldset>}
            {template.hashtag && <>
              <label className="cinematic-toggle"><input type="checkbox" checked={includeHashtag}
                onChange={event=>change(()=>setIncludeHashtag(event.target.checked))}/>{t('cinematic.hashtag')}</label>
              {includeHashtag && <>
                <Field label={t('cinematic.messageLanguage')}>
                  <select value={messageLanguage ?? locale}
                    onChange={event=>change(()=>setMessageLanguage(event.target.value as MessageLanguage))}>
                    <option value="en" lang="en">English</option>
                    <option value="hi" lang="hi">हिन्दी</option>
                    <option value="hi-Latn">Hinglish</option>
                  </select>
                </Field>
                <Input label={t('cinematic.override')} value={hashtag} onChange={event=>change(()=>setHashtag(event.target.value))}/>
              </>}
            </>}
            {template.customClosing && <>
              <Field label={t('cinematic.closing')}>
                <textarea rows={2} value={closing} aria-describedby="cinematic-closing-limit"
                  onChange={event=>change(()=>setClosing(event.target.value))}/>
              </Field>
              <p className="muted" id="cinematic-closing-limit">{t('cinematic.closingLimit')}</p>
            </>}
            <Submit busy={action.pending}>{t('cinematic.generate')}</Submit>
          </fieldset>
        </form>}
      </div>
      {generated && <StoryboardPanel id={id} generated={generated} onReload={()=>generate(generated.options)}/>}
    </div>
    <VideoRenderPanel key={id} id={id} draft={generated}
      reloadStoryboard={()=>{if(generated) generate(generated.options);}}/>
  </section>;
}

function StoryboardPanel({id,generated,onReload}:{id:string;generated:Generated;onReload:()=>void}) {
  const [selected,setSelected] = useState(0);
  const page = Math.floor(selected/pageSize);
  return <ScenePage key={page} id={id} generated={generated} selected={selected}
    setSelected={setSelected} onReload={onReload}/>;
}

function ScenePage({id,generated,selected,setSelected,onReload}:{
  id:string;generated:Generated;selected:number;setSelected:(value:number)=>void;onReload:()=>void;
}) {
  const {language,t} = useLocale();
  const {story,options} = generated;
  const format = new Intl.NumberFormat(language,{maximumFractionDigits:3});
  const seconds=(ms:number)=>format.format(ms/1000);
  const first = Math.floor(selected/pageSize)*pageSize;
  const pending = useRef(new Map<string,Frame>());
  const [frames,setFrames] = useState<ReadonlyMap<string,Frame>>(new Map());
  const [stale,setStale] = useState(false);
  const [retry,setRetry] = useState(0);
  const scene = story.scenes[selected];
  const chosen = frames.get(scene.sceneKey);
  const page = story.scenes.slice(first,first+pageSize);

  useEffect(()=>{
    const cache = pending.current;
    return ()=>release(cache);
  },[]);
  useEffect(()=>{
    if (stale) return;
    const cache = pending.current;
    const controller = new AbortController();
    const ordered = [scene,...story.scenes.slice(first,first+pageSize).filter(item=>item.sceneKey!==scene.sceneKey)];
    void (async()=>{
      for (const item of ordered) {
        if (controller.signal.aborted) break;
        if (cache.has(item.sceneKey)) continue;
        try {
          const png = await readFrame(id,item.sceneKey,options,story.snapshotFingerprint,controller.signal);
          if (controller.signal.aborted) break;
          cache.set(item.sceneKey,{url:URL.createObjectURL(png)});
        } catch (error) {
          if (controller.signal.aborted) break;
          if (error instanceof ApiError && error.status===409) {
            release(cache);
            setFrames(new Map());
            setStale(true);
            break;
          }
          cache.set(item.sceneKey,{error});
        }
        setFrames(new Map(cache));
      }
    })();
    return ()=>controller.abort();
  },[id,options,story,scene,first,retry,stale]);

  return <div className="cinematic-results">
    <p className="notice" role="status">{t('cinematic.duration',{duration:seconds(story.totalDurationMs)})}</p>
    {story.warnings.includes('UNSUPPORTED_GLYPHS') && <p className="muted">{t('cinematic.warning')}</p>}
    {stale ? <>
      <p className="alert" role="alert">{t('cinematic.stale')}</p>
      <button type="button" onClick={onReload}>{t('cinematic.reload')}</button>
    </> : <>
      <figure className="cinematic-main-frame">
        <figcaption>
          <h3 lang={story.locale}>{scene.title}</h3>
          <p className="muted">{t('cinematic.segment',{start:seconds(scene.startMs),duration:seconds(scene.durationMs)})}
            {' · '}{scene.transitionOut.type==='CUT' ? t('cinematic.cut') : t('cinematic.crossfade',{duration:seconds(scene.transitionOut.durationMs)})}</p>
        </figcaption>
        {chosen?.url && <img src={chosen.url} alt={t('cinematic.labeledImage',{title:scene.title})} width={576} height={1024}/>}
        {!chosen && <Loading/>}
        {chosen?.error!==undefined && <>
          <Alert error={chosen.error}/>
          <button type="button" onClick={()=>{
            const cache = pending.current;
            cache.delete(scene.sceneKey);
            setFrames(new Map(cache));
            setRetry(value=>value+1);
          }}>
            {t('cinematic.retry')}
          </button>
        </>}
      </figure>
      <ol className="cinematic-frames" aria-label={t('cinematic.frames')} start={first+1}>
        {page.map((item,index)=><li key={item.sceneKey}>
          <button type="button" aria-pressed={selected===first+index} aria-label={t('cinematic.select',{title:item.title})}
            onClick={()=>setSelected(first+index)}>
            {frames.get(item.sceneKey)?.url && <img src={frames.get(item.sceneKey)?.url} alt="" width={576} height={1024}/>}
            <span lang={story.locale}>{item.title}</span>
          </button>
        </li>)}
      </ol>
      {story.scenes.length>pageSize && <div className="actions">
        <button type="button" disabled={first===0} onClick={()=>setSelected(first-pageSize)}>{t('cinematic.previous')}</button>
        <button type="button" disabled={first+pageSize>=story.scenes.length} onClick={()=>setSelected(first+pageSize)}>{t('cinematic.next')}</button>
      </div>}
    </>}
  </div>;
}

function release(frames:Map<string,Frame>) {
  for (const frame of frames.values()) if (frame.url) URL.revokeObjectURL(frame.url);
  frames.clear();
}
