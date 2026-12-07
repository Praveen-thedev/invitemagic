import {useState} from 'react';
import {useQuery,useQueryClient} from '@tanstack/react-query';
import {api,ApiError} from '../../api/client';
import {Alert,Empty,Field,Input,Loading,Notice,useAction} from '../../components/UI';
import {useLocale,type MessageKey} from '../../i18n/locale';
import type {Ceremony,CeremonyFields,CeremonySchedule as Schedule,CeremonyType} from '../../types/api';

export const ceremonyTypes: CeremonyType[] = ['ENGAGEMENT','MEHENDI','HALDI','TILAK','SANGEET','WEDDING','RECEPTION','CUSTOM'];
const limit = 30;
const textFields = [
  ['title','ceremony.title',150],
  ['venueName','ceremony.venue',255],
  ['city','ceremony.city',150],
  ['mapUrl','ceremony.map',2048],
  ['dressCode','ceremony.dress',150],
  ['venueAddress','ceremony.address',500],
  ['description','ceremony.description',2000],
] as const satisfies ReadonlyArray<readonly [keyof CeremonyFields,MessageKey,number]>;

type Draft = {fields: CeremonyFields; scheduleVersion: number; row?: Pick<Ceremony,'id'|'version'>};

function fields(row?: Ceremony): CeremonyFields {
  return {
    ceremonyType:row?.ceremonyType ?? 'WEDDING', title:row?.title ?? '', ceremonyDate:row?.ceremonyDate ?? '',
    startTime:row?.startTime ?? null, endTime:row?.endTime ?? null, venueName:row?.venueName ?? null,
    venueAddress:row?.venueAddress ?? null, city:row?.city ?? null, mapUrl:row?.mapUrl ?? null,
    dressCode:row?.dressCode ?? null, description:row?.description ?? null, themeCode:row?.themeCode ?? null,
  };
}

function mapLink(value: string | null): string | undefined {
  if (!value || !/^https:\/\//i.test(value) || /[\s\\\p{Cc}]|%(?:[01][\da-f]|7f)/iu.test(value)) return;
  try {
    const url = new URL(value);
    if (url.hostname && !url.username && !url.password) return url.href;
  } catch { /* Only display valid links. */ }
}

const length = (value:string) => Array.from(value.normalize('NFC').trim()).length;

export function CeremonySchedule({id,eventId}:{id:string;eventId:number}) {
  const {t} = useLocale();
  const cache = useQueryClient();
  const key = ['ceremonies',eventId,id] as const;
  const query = useQuery({queryKey:key,queryFn:()=>api.ceremonySchedule(id)});
  const action = useAction();
  const [draft,setDraft] = useState<Draft|null>(null);
  const [reviewed,setReviewed] = useState<number|null>(null);
  const [validation,setValidation] = useState('');
  const [saved,setSaved] = useState(false);
  const current = query.data;
  const conflict = action.error instanceof ApiError
    && (action.error.status === 409 || (action.error.status === 404 && !!draft?.row));
  const latestRow = current?.ceremonies.find(row=>row.id===draft?.row?.id);

  function open(schedule:Schedule,row?:Ceremony,copy=false) {
    const next = fields(row);
    if (copy) {
      next.title = t('ceremony.WEDDING');
      next.ceremonyDate = schedule.primary.date;
      next.city = schedule.primary.city;
      if (length(schedule.primary.venue) <= 255) next.venueName = schedule.primary.venue;
      else next.venueAddress = schedule.primary.venue;
    }
    action.clearError();
    setSaved(false);
    setReviewed(null);
    setValidation('');
    setDraft({fields:next,scheduleVersion:schedule.scheduleVersion,row});
  }

  function change<K extends keyof CeremonyFields>(name:K,value:CeremonyFields[K]) {
    setValidation('');
    setDraft(previous=>previous && {...previous,fields:{...previous.fields,[name]:value}});
  }

  function write(work:()=>Promise<Schedule>) {
    setSaved(false);
    setReviewed(null);
    void action.run(async()=>{
      await cache.cancelQueries({queryKey:key,exact:true});
      const result = await work();
      cache.setQueryData(key,result);
      void cache.invalidateQueries({
        queryKey:['ceremonies',eventId],predicate:query=>query.queryKey[2]!==id,
      });
      setDraft(null);
      setSaved(true);
    });
  }

  function save(value:Draft) {
    const input = value.fields;
    if (length(input.title) === 0) {
      setValidation(t('ceremony.requiredTitle'));
      return;
    }
    const tooLong = textFields.find(([name,,max])=>length(input[name] ?? '')>max);
    if (tooLong) {
      setValidation(t('ceremony.length',{field:t(tooLong[1]),max:tooLong[2]}));
      return;
    }
    if (input.endTime && (!input.startTime || input.endTime <= input.startTime)) {
      setValidation(t('ceremony.timeError'));
      return;
    }
    if (input.mapUrl?.trim() && !mapLink(input.mapUrl.trim())) {
      setValidation(t('ceremony.mapError'));
      return;
    }
    const body = {...input,scheduleVersion:value.scheduleVersion,version:value.row?.version};
    write(()=>value.row ? api.editCeremony(id,value.row.id,body) : api.addCeremony(id,body));
  }

  async function reload() {
    const latest = await query.refetch();
    if (!latest.isSuccess) return;
    setReviewed(latest.data.scheduleVersion);
    if (!draft) action.clearError();
  }

  function move(schedule:Schedule,index:number,direction:number) {
    const ids = schedule.ceremonies.map(row=>row.id);
    const other = index+direction;
    [ids[index],ids[other]] = [ids[other],ids[index]];
    write(()=>api.reorderCeremonies(id,schedule.scheduleVersion,ids));
  }

  return <section className="panel" aria-labelledby="ceremony-heading">
    <h2 id="ceremony-heading">{t('ceremony.heading')}</h2>
    <p>{t('ceremony.scope')}</p>
    {query.isPending && <Loading/>}
    <Alert error={query.error || action.error || validation}/>
    {(query.isError || conflict) && <div>
      {conflict && <p>{t('ceremony.conflict')}</p>}
      <button type="button" disabled={query.isFetching || action.pending} onClick={()=>void reload()}>
        {t('ceremony.retry')}
      </button>
      {conflict && current && draft && current.scheduleVersion === reviewed && <>
        {draft.row && !latestRow && <p>{t('ceremony.deleted')}</p>}
        <button type="button" disabled={!latestRow && current.ceremonies.length >= limit} onClick={()=>{
          setDraft({...draft,scheduleVersion:current.scheduleVersion,row:latestRow});
          action.clearError();
          setReviewed(null);
        }}>{t(draft.row && !latestRow ? 'ceremony.newFromDraft' : 'ceremony.useLatest')}</button>
      </>}
    </div>}
    <Notice>{saved && t('ceremony.saved')}</Notice>
    {current && <>
      <h3>{t('ceremony.primary')}</h3>
      <p><time dateTime={current.primary.date}>{current.primary.date}</time>
        {' · '}{[current.primary.venue,current.primary.city].filter(Boolean).join(', ')}</p>
      {current.ceremonies.length === 0 && <Empty>{t('ceremony.empty')}</Empty>}
      {current.ceremonies.map((row,index)=>{
        const link = mapLink(row.mapUrl);
        return <article className="panel" aria-label={row.title} key={row.id}>
          <p className="muted">{t('ceremony.position',{position:index+1,total:current.ceremonies.length})} · {t(`ceremony.${row.ceremonyType}`)}</p>
          <h3>{row.title}</h3>
          <p><time dateTime={row.ceremonyDate}>{row.ceremonyDate}</time>
            {row.startTime && <> · <time dateTime={row.startTime}>{row.startTime}</time>
              {row.endTime && <>–<time dateTime={row.endTime}>{row.endTime}</time></>}</>}</p>
          {[row.venueName,row.venueAddress,row.city].some(Boolean)
            && <p>{[row.venueName,row.venueAddress,row.city].filter(Boolean).join(', ')}</p>}
          {link && <p><a href={link} target="_blank" rel="noopener noreferrer">{t('ceremony.openMap')}</a></p>}
          {row.dressCode && <p>{t('ceremony.dress')} · {row.dressCode}</p>}
          {row.description && <p className="message-text">{row.description}</p>}
          <div className="actions">
            <button type="button" disabled={action.pending || !!draft || conflict} onClick={()=>open(current,row)}>{t('ceremony.edit')}</button>
            <button type="button" disabled={action.pending || !!draft || conflict} onClick={()=>{
              if (window.confirm(t('ceremony.removeConfirm',{title:row.title}))) {
                write(()=>api.deleteCeremony(id,row.id,current.scheduleVersion,row.version));
              }
            }}>{t('ceremony.remove')}</button>
            <button type="button" disabled={action.pending || !!draft || conflict || index===0}
              onClick={()=>move(current,index,-1)}>{t('ceremony.up')}</button>
            <button type="button" disabled={action.pending || !!draft || conflict || index===current.ceremonies.length-1}
              onClick={()=>move(current,index,1)}>{t('ceremony.down')}</button>
          </div>
        </article>;
      })}
      {current.ceremonies.length >= limit && <p>{t('ceremony.limit')}</p>}
      {!draft && <div className="actions">
        <button type="button" disabled={action.pending || conflict || current.ceremonies.length >= limit}
          onClick={()=>open(current)}>{t('ceremony.add')}</button>
        <button type="button" disabled={action.pending || conflict || current.ceremonies.length >= limit} onClick={()=>{
          if (window.confirm(t('ceremony.copyConfirm'))) open(current,undefined,true);
        }}>{t('ceremony.copy')}</button>
      </div>}
    </>}
    {draft && <form onSubmit={event=>{event.preventDefault();if (!conflict) save(draft);}}>
      <fieldset disabled={action.pending}>
        <legend>{t(draft.row?'ceremony.edit':'ceremony.add')}</legend>
        <Field label={t('ceremony.type')}>
          <select value={draft.fields.ceremonyType} onChange={event=>change('ceremonyType',event.target.value as CeremonyType)}>
            {ceremonyTypes.map(type=><option key={type} value={type}>{t(`ceremony.${type}`)}</option>)}
          </select>
        </Field>
        <Input label={t('ceremony.title')} required value={draft.fields.title} onChange={event=>change('title',event.target.value)}/>
        <Input label={t('ceremony.date')} type="date" required min="1000-01-01" max="9999-12-31"
          value={draft.fields.ceremonyDate} onChange={event=>change('ceremonyDate',event.target.value)}/>
        <p className="muted" id="ceremony-times">{t('ceremony.timezone')}</p>
        <Input label={t('ceremony.start')} type="time" aria-describedby="ceremony-times"
          value={draft.fields.startTime ?? ''} onChange={event=>change('startTime',event.target.value)}/>
        <Input label={t('ceremony.end')} type="time" aria-describedby="ceremony-times"
          value={draft.fields.endTime ?? ''} onChange={event=>change('endTime',event.target.value)}/>
        {textFields.slice(1,5).map(([name,label])=><Input key={name} label={t(label)}
          type={name==='mapUrl'?'url':'text'} value={draft.fields[name] ?? ''}
          onChange={event=>change(name,event.target.value)}/>)}
        {textFields.slice(5).map(([name,label])=><Field key={name} label={t(label)}>
          <textarea rows={2} value={draft.fields[name] ?? ''} onChange={event=>change(name,event.target.value)}/>
        </Field>)}
        <div className="actions">
          <button className="button" type="submit" disabled={action.pending || conflict}>
            {t(action.pending?'ui.pleaseWait':'ceremony.save')}
          </button>
          <button type="button" onClick={()=>{
            setDraft(null);setReviewed(null);setValidation('');action.clearError();
          }}>{t('ceremony.cancel')}</button>
        </div>
      </fieldset>
    </form>}
  </section>;
}
