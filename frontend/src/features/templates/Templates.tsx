import {useLocale,previewPath,type Language} from '../../i18n/locale';
import {useState} from 'react';
import {Link,useParams} from 'react-router-dom';
import {useQuery} from '@tanstack/react-query';
import {api} from '../../api/client';
import {Alert,Empty,Heading,Image,Loading,Field} from '../../components/UI';
import {designDescription,designName,FamilyMeta,FamilyThumbnail,useFamilyFilter} from './FamilyCatalog';
export function Templates(){
  const {language,t}=useLocale();
  const query=useQuery({queryKey:['templates'],queryFn:api.templates});
  const filtered=useFamilyFilter(query.data??[]);
  return <><Heading eyebrow={t("ui.madeForYourMoment")} title={t("ui.aFirstImpressionToTreasure")}><p className="lede">{t("ui.chooseADesignThatFeelsLikeTheTwo")}</p></Heading>
    <Alert error={query.error}/>{query.isPending&&<Loading/>}{query.data&&filtered.controls}
    {query.data?.length===0&&<Empty>{t("ui.ourCollectionIsBeingPreparedPleaseReturnSoon")}</Empty>}
    {!!query.data?.length&&!filtered.visible.length&&<Empty>{t('collection.empty')}</Empty>}
    <div className="template-grid">{filtered.visible.map(design=><article className="template-card" key={design.id}>
      <Link to={`/templates/${design.templateCode}`}>
        <FamilyThumbnail design={design}/><FamilyMeta design={design}/>
        <h2>{designName(design,language)}</h2>
        {designDescription(design,language)&&<p>{designDescription(design,language)}</p>}
        <span className="text-link">{t("ui.exploreThisDesign")} <span aria-hidden="true">↗</span></span>
      </Link>
    </article>)}</div>
  </>;
}
export function TemplateDetail(){
  const {language,t}=useLocale();
  const {code=''}=useParams();
  const [cardLanguage,setCardLanguage]=useState<Language>('en');
  const query=useQuery({queryKey:['templates'],queryFn:api.templates});
  const template=query.data?.find(design=>design.templateCode===code);
  return <><Link to="/templates" className="back-link">{t("ui.allDesigns")}</Link>
    {query.isPending?<Loading/>:template?<div className="split">
      <Image path={previewPath(template.previewUrl,cardLanguage)} alt={designName(template,language)}/>
      <div>
        <FamilyMeta design={template}/><h1>{designName(template,language)}</h1>
        <p className="lede">{designDescription(template,language)??t("ui.yourNamesYourMomentBeautifullyBroughtTogether")}</p>
        <Field label={t('invitation.create.cardLanguage')}><select value={cardLanguage} onChange={e=>setCardLanguage(e.target.value as Language)}>
          <option value="en" lang="en">English</option><option value="hi" lang="hi">हिन्दी</option>
        </select></Field>
        <Link className="button" to={`/invitations/new?template=${encodeURIComponent(template.templateCode)}${cardLanguage==='hi'?'&language=hi':''}`}>{t("ui.makeItYours")}</Link>
        {template.family&&<p><Link to={`/invitations/new/studio?template=${encodeURIComponent(template.templateCode)}&language=${cardLanguage}`}>{t('collection.openStudio')}</Link></p>}
        <p>{t("ui.previewUsesSampleDetailsYourInvitationIsGenerated")}</p>
      </div>
    </div>:<Empty>{t("ui.thisDesignIsUnavailable")}{" "}<Link to="/templates">{t("ui.exploreActiveDesigns")}</Link></Empty>}
    <Alert error={query.error}/>
  </>;
}
