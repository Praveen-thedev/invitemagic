import {useEffect,useRef,useState,type PointerEvent} from 'react';
import {useQuery,useQueryClient} from '@tanstack/react-query';
import {blob} from '../../api/client';
import {Alert,Field,Input,Loading,useAction} from '../../components/UI';
import {useLocale,type MessageKey} from '../../i18n/locale';
import {studioApi,type CouplePhoto,type Crop,type DesignCapability,type Payload,type Personalization} from './studioApi';
import './personalization.css';

const defaultCrop:Crop={x:500,y:500,zoom:1000};
const defaults:Personalization={version:1,palette:'ORIGINAL',font:'LORA',monogram:'DEFAULT',initials:null,
  firstFamily:null,secondFamily:null,photo:null,crop:null};
const paletteLabels:Record<string,MessageKey>={ORIGINAL:'personal.original',LAVENDER:'personal.lavender',MIDNIGHT:'personal.midnight'};
const fontLabels:Record<string,MessageKey>={LORA:'personal.lora',LORA_ITALIC:'personal.italic'};
const monogramLabels={DEFAULT:'personal.original',HIDE:'personal.hide',AUTO:'personal.auto',CUSTOM:'personal.custom'} as const;

export function capabilityFor(list:DesignCapability[]|undefined,payload:Payload){
  return list?.find(item=>item.card===payload.cardTemplate && (payload.format!=='BOTH'||
    item.video===payload.videoTemplate&&item.videoVersion===payload.videoVersion));
}

function Portrait({draft,photo,crop,onCrop}:{draft:string;photo:CouplePhoto;crop:Crop;onCrop:(value:Crop)=>void}){
  const {t}=useLocale();
  const [result,setResult]=useState<{url:string|null}|null>(null);
  const drag=useRef<{x:number;y:number;crop:Crop;width:number}|null>(null);
  useEffect(()=>{
    const controller=new AbortController();let url:string|undefined;
    void blob(studioApi.photo(draft,photo.id),true,controller.signal).then(({blob:file})=>{
      if(controller.signal.aborted)return;
      if(file.type!=='image/jpeg'){setResult({url:null});return;}
      url=URL.createObjectURL(file);setResult({url});
    }).catch(()=>{if(!controller.signal.aborted)setResult({url:null});});
    return ()=>{controller.abort();if(url)URL.revokeObjectURL(url);};
  },[draft,photo.id]);
  const edge=Math.min(photo.width,photo.height)*1000/crop.zoom;
  const width=photo.width/edge*100,height=photo.height/edge*100;
  const clamp=(value:number)=>Math.round(Math.min(1000,Math.max(0,value)));
  function move(e:PointerEvent<HTMLDivElement>){
    const initial=drag.current;
    if(!initial)return;
    const travelX=initial.width*(width-100)/100, travelY=initial.width*(height-100)/100;
    onCrop({...initial.crop,x:travelX>0?clamp(initial.crop.x-(e.clientX-initial.x)*1000/travelX):initial.crop.x,
      y:travelY>0?clamp(initial.crop.y-(e.clientY-initial.y)*1000/travelY):initial.crop.y});
  }
  return <div className="portrait-crop-frame" onPointerDown={e=>{
    if(!result?.url)return;
    e.currentTarget.setPointerCapture(e.pointerId);
    drag.current={x:e.clientX,y:e.clientY,crop,width:e.currentTarget.clientWidth};
  }} onPointerMove={move} onLostPointerCapture={()=>{drag.current=null;}}>
    {result?.url?<img src={result.url} draggable={false} alt={t('personal.cropPreview')} style={{width:`${width}%`,height:`${height}%`,
      left:`${-(width-100)*crop.x/1000}%`,top:`${-(height-100)*crop.y/1000}%`}}/>:
      <p role="status">{t(result?'personal.photoUnavailable':'ui.preparingYourPreview')}</p>}
  </div>;
}

export function DesignPersonalization({id,value,onChange,save}:{id:string;value:Payload;onChange:(next:Payload)=>void;save:()=>Promise<unknown>}){
  const {t}=useLocale();
  const capabilities=useQuery({queryKey:['studio-capabilities'],queryFn:({signal})=>studioApi.capabilities(signal)});
  const cap=capabilityFor(capabilities.data?.personalization,value);
  const photos=useQuery({queryKey:['studio-photos',id],queryFn:({signal})=>studioApi.photos(id,signal),enabled:!!cap?.photo});
  const settings=value.personalization??defaults;
  const latest=useRef(value);
  useEffect(()=>{latest.current=value;},[value]);
  const action=useAction();
  const cache=useQueryClient();
  const [consent,setConsent]=useState(false);
  const [file,setFile]=useState<{photo:File;key:string}|null>(null);
  const [fileVersion,setFileVersion]=useState(0);
  const selected=photos.data?.find(item=>item.id===settings.photo);
  const crop=settings.crop??defaultCrop;
  function update(patch:Partial<Personalization>){
    const last=latest.current;
    const next={...last,personalization:{...(last.personalization??defaults),...patch}};
    latest.current=next;
    onChange(next);
  }
  function clear(all:boolean){
    const old=latest.current;
    const idToRemove=old.personalization?.photo;
    if(all){const next={...old,personalization:null};latest.current=next;onChange(next);}
    else update({photo:null,crop:null});
    if(idToRemove) void action.run(async()=>{
      await save();await studioApi.removePhoto(id,idToRemove);await photos.refetch();
    });
  }
  function upload(){
    if(!file||!consent)return;
    void action.run(async()=>{
      await save();
      const photo=await studioApi.uploadPhoto(id,file.key,file.photo);
      cache.setQueryData<CouplePhoto[]>(['studio-photos',id],previous=>[photo,...(previous??[]).filter(item=>item.id!==photo.id)]);
      update({photo:photo.id,crop:defaultCrop});
      setFile(null);setFileVersion(version=>version+1);
      await save();
    });
  }

  return <section className="design-personalization" aria-labelledby="design-customization">
    <div className="design-personalization-heading"><h3 id="design-customization">{t('personal.title')}</h3>
      {cap&&<span className="badge">{t(value.format==='BOTH'?'personal.both':'personal.card')}</span>}</div>
    <Alert error={capabilities.error||action.error}/>
    {capabilities.isPending?<Loading/>:!cap?<p>{t('personal.unavailable')}</p>:<fieldset disabled={action.pending}>
      {cap.photo?<div className="design-photo">
        <div><h4>{t('personal.photo')}</h4><p>{t('personal.photoHelp')}</p>
          <label className="cinematic-toggle"><input type="checkbox" checked={consent} onChange={e=>setConsent(e.target.checked)}/>{t('personal.consent')}</label>
          <Input key={fileVersion} type="file" accept="image/jpeg,image/png" label={t('personal.choosePhoto')}
            onChange={e=>{const photo=e.target.files?.[0];setFile(photo?{photo,key:crypto.randomUUID()}:null);}}/>
          <button type="button" disabled={!file||!consent} onClick={upload}>{t('personal.upload')}</button>
          <Alert error={photos.error}/>
          {photos.data?.filter(item=>item.id!==settings.photo).map((item,index)=><div key={item.id} className="portrait-previous">
            <button type="button" onClick={()=>update({photo:item.id,crop:defaultCrop})}>{t('personal.reuse',{number:index+1})}</button>
            <button type="button" onClick={()=>void action.run(async()=>{await save();await studioApi.removePhoto(id,item.id);await photos.refetch();})}>{t('personal.deleteUnused',{number:index+1})}</button>
          </div>)}
        </div>
        {settings.photo&&<div>
          {selected?<Portrait key={selected.id} draft={id} photo={selected} crop={crop} onCrop={value=>update({crop:value})}/>:<Loading/>}
          <p className="muted">{t('personal.cropHelp')}</p>
          <div className="portrait-controls">{([['x','personal.x',0,100],['y','personal.y',0,100],['zoom','personal.zoom',100,300]] as const)
            .map(([key,label,min,max])=><Input key={key} type="number" label={t(label)} min={min} max={max} step={1} value={Math.round(crop[key]/10)}
              onChange={e=>{const value=e.target.valueAsNumber;if(Number.isFinite(value))update({crop:{...crop,[key]:Math.round(Math.max(min,Math.min(max,value))*10)}});}}/>)}</div>
          <div className="actions"><button type="button" onClick={()=>update({crop:defaultCrop})}>{t('personal.resetCrop')}</button>
            <button type="button" className="danger" onClick={()=>clear(false)}>{t('personal.remove')}</button></div>
        </div>}
      </div>:<p>{t('personal.noPhoto')}</p>}
      <fieldset className="design-palettes"><legend>{t('personal.palette')}</legend>
        {cap.palettes.map(palette=><label key={palette.id}><input type="radio" name="personal-palette" checked={settings.palette===palette.id}
          onChange={()=>update({palette:palette.id})}/><span className="design-swatches" aria-hidden="true">
          {palette.swatches.map(color=><i key={color} style={{backgroundColor:color}}/>)}</span>{t(paletteLabels[palette.id]??'personal.original')}</label>)}
      </fieldset>
      <div className="form-grid">
        <Field label={t('personal.font')}><select value={settings.font} onChange={e=>update({font:e.target.value})}>
          {cap.fonts.map(font=><option key={font} value={font}>{t(fontLabels[font]??'personal.lora')}</option>)}
        </select></Field>
        <Field label={t('personal.monogram')}><select value={settings.monogram} onChange={e=>update({monogram:e.target.value as Personalization['monogram'],initials:null})}>
          {Object.entries(monogramLabels).map(([key,label])=><option key={key} value={key}>{t(label)}</option>)}
        </select></Field>
        {settings.monogram==='CUSTOM'&&<Input label={t('personal.initials')} value={settings.initials??''} maxLength={24} required
          onChange={e=>update({initials:e.target.value||null})}/>}
        <Input label={t('personal.familyOne')} value={settings.firstFamily??''} maxLength={80} onChange={e=>update({firstFamily:e.target.value||null})}/>
        <Input label={t('personal.familyTwo')} value={settings.secondFamily??''} maxLength={80} onChange={e=>update({secondFamily:e.target.value||null})}/>
      </div>
      <p className="muted">{t('personal.familyHelp')}</p>
      <div className="actions"><button type="button" className="quiet" onClick={()=>update({palette:'ORIGINAL',font:'LORA',monogram:'DEFAULT',initials:null})}>{t('personal.resetStyle')}</button>
        <button type="button" className="quiet" onClick={()=>update({firstFamily:null,secondFamily:null})}>{t('personal.resetFamily')}</button>
        {value.personalization&&<button type="button" onClick={()=>{if(window.confirm(t('personal.confirmReset')))clear(true);}}>{t('personal.resetAll')}</button>}</div>
    </fieldset>}
  </section>;
}
