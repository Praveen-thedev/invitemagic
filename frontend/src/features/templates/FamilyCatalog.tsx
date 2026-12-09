import {useState} from 'react';
import {apiUrl} from '../../api/client';
import {Field,Input} from '../../components/UI';
import {categoryName,previewPath,templateName,translate,useLocale,type Language,type MessageKey} from '../../i18n/locale';
import type {Template} from '../../types/api';

const categories:Record<string,MessageKey>={
  PALACE:'collection.palace', BOTANICAL:'collection.botanical', HERITAGE:'collection.heritage',
  ART_DECO:'collection.deco', EDITORIAL:'collection.editorial',
};
export function designName(template:Template,language:Language) {
  return template.family?.names[language]??templateName(template.templateCode,template.templateName,language);
}
export function designDescription(template:Template,language:Language) {
  if (template.family) return template.family.description[language];
  if (template.templateCode === 'BOTANICAL') return translate('template.botanicalDescription',{},language);
  if (template.templateCode === 'ROYAL_MAROON') return translate('template.royalMaroonDescription',{},language);
}
export function designCategory(template:Template) {return template.family?.category??template.category??'WEDDING';}
export function matchDesigns(designs:Template[],language:Language,search:string,category:string) {
  const needle=search.normalize('NFC').toLocaleLowerCase(language).trim();
  return designs.filter(design=>
    (!category||designCategory(design)===category) &&
    designName(design,language).normalize('NFC').toLocaleLowerCase(language).includes(needle));
}

export function useFamilyFilter(designs:Template[]) {
  const {language,t}=useLocale();
  const [search,setSearch]=useState('');
  const [category,setCategory]=useState('');
  const options=[...new Set(designs.map(designCategory))];
  return {
    visible:matchDesigns(designs,language,search,category),
    controls:<div className="collection-filters">
      <Input type="search" label={t('collection.search')} value={search} onChange={event=>setSearch(event.target.value)}/>
      <Field label={t('ui.collection')}>
        <select value={category} onChange={event=>setCategory(event.target.value)}>
          <option value="">{t('ui.allCollections')}</option>
          {options.map(item=><option key={item} value={item}>{categories[item]?t(categories[item]):categoryName(item,language)}</option>)}
        </select>
      </Field>
    </div>,
  };
}

export function FamilyMeta({design,rendererAvailable}:{design:Template;rendererAvailable?:boolean}) {
  const {language,t}=useLocale();
  const category=designCategory(design);
  return <div className="collection-meta">
    <span className="eyebrow">{categories[category]?t(categories[category]):categoryName(category,language)}</span>
    <div className="collection-formats" aria-label={t('collection.formats')}>
      <span>PNG / PDF</span>
      {design.family&&<span>{rendererAvailable===false?t('collection.videoUnavailable'):'MP4'}</span>}
    </div>
  </div>;
}

export function FamilyThumbnail({design}:{design:Template}) {
  const {language,t}=useLocale();
  const [failed,setFailed]=useState<string|null>(null);
  const preview=design.family?design.previewUrl+(design.previewUrl.includes('?')?'&':'?')+'size=thumbnail':design.previewUrl;
  const path=previewPath(preview,language);
  return <div className="collection-thumb">
    {failed===path?<p role="status">{t('ui.previewUnavailable')}</p>:
      <img loading="lazy" decoding="async" width="1080" height="1350" src={apiUrl(path)}
        alt={t('template.thumbnail',{name:designName(design,language)})} onError={()=>setFailed(path)}/>}
  </div>;
}
