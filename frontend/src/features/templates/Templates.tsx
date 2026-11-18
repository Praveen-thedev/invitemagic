import {useLocale,templateName,categoryName,previewPath,type Language} from '../../i18n/locale';
import {useState} from 'react';
import {Link,useParams} from 'react-router-dom';
import {useQuery} from '@tanstack/react-query';
import {api} from '../../api/client';
import {Alert,Empty,Heading,Image,Loading,Field} from '../../components/UI';
export function Templates(){
  const {language,t}=useLocale();
  const query=useQuery({queryKey:['templates'],queryFn:api.templates});const [category,setCategory]=useState('');
  const categories=[...new Set(query.data?.map(t=>t.category).filter((value):value is string=>Boolean(value)))];
  return <><Heading eyebrow={t("ui.madeForYourMoment")} title={t("ui.aFirstImpressionToTreasure")}><p className="lede">{t("ui.chooseADesignThatFeelsLikeTheTwo")}</p></Heading>
    <Alert error={query.error}/>{query.isPending&&<Loading/>}{categories.length>1&&<Field label={t("ui.collection")}><select value={category} onChange={e=>setCategory(e.target.value)}><option value="">{t("ui.allCollections")}</option>{categories.map(c=><option key={c} value={c}>{categoryName(c,language)}</option>)}</select></Field>}
    {query.data?.length===0&&<Empty>{t("ui.ourCollectionIsBeingPreparedPleaseReturnSoon")}</Empty>}
    <div className="template-grid">{query.data?.filter(t=>!category||t.category===category) .map(design=><article className="template-card" key={design.id}><Link to={`/templates/${design.templateCode}`}><Image path={design.previewUrl} alt={t('template.thumbnail',{name:templateName(design.templateCode,design.templateName,language)})}/><p className="eyebrow">{design.category?categoryName(design.category,language):t("ui.weddingCollection")}</p><h2>{templateName(design.templateCode,design.templateName,language)}</h2><span className="text-link">{t("ui.exploreThisDesign")} <span aria-hidden="true">↗</span></span></Link></article>)}</div>
  </>;
}
export function TemplateDetail(){
  const {language,t}=useLocale();const {code=''}=useParams();const [cardLanguage,setCardLanguage]=useState<Language>('en');const query=useQuery({queryKey:['templates'],queryFn:api.templates});const template=query.data?.find(t=>t.templateCode===code);return <><Link to="/templates" className="back-link">{t("ui.allDesigns")}</Link>{query.isPending?<Loading/>:template?<div className="split"><Image path={previewPath(template.previewUrl,cardLanguage)} alt={templateName(template.templateCode,template.templateName,language)}/><div><p className="eyebrow">{template.category?categoryName(template.category,language):t("ui.theCollection")}</p><h1>{templateName(template.templateCode,template.templateName,language)}</h1><p className="lede">{t("ui.yourNamesYourMomentBeautifullyBroughtTogether")}</p><Field label={t('invitation.create.cardLanguage')}><select aria-label={t('invitation.create.cardLanguage')} value={cardLanguage} onChange={e=>setCardLanguage(e.target.value as Language)}><option value="en" lang="en">English</option><option value="hi" lang="hi">हिन्दी</option></select></Field><Link className="button" to={`/invitations/new?template=${encodeURIComponent(template.templateCode)}${cardLanguage==='hi'?'&language=hi':''}`}>{t("ui.makeItYours")}</Link><p>{t("ui.previewUsesSampleDetailsYourInvitationIsGenerated")}</p></div></div>:<Empty>{t("ui.thisDesignIsUnavailable")}{" "}<Link to="/templates">{t("ui.exploreActiveDesigns")}</Link></Empty>}<Alert error={query.error}/></>;}
