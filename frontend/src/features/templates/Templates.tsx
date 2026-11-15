import {useState} from 'react';
import {Link,useParams} from 'react-router-dom';
import {useQuery} from '@tanstack/react-query';
import {api} from '../../api/client';
import {Alert,Empty,Heading,Image,Loading,Field} from '../../components/UI';
export function Templates(){
  const query=useQuery({queryKey:['templates'],queryFn:api.templates});const [category,setCategory]=useState('');
  const categories=[...new Set(query.data?.map(t=>t.category).filter((value):value is string=>Boolean(value)))];
  return <><Heading eyebrow="Made for your moment" title="A first impression to treasure"><p className="lede">Choose a design that feels like the two of you.</p></Heading>
    <Alert error={query.error}/>{query.isPending&&<Loading/>}{categories.length>1&&<Field label="Collection"><select value={category} onChange={e=>setCategory(e.target.value)}><option value="">All collections</option>{categories.map(c=><option key={c}>{c}</option>)}</select></Field>}
    {query.data?.length===0&&<Empty>Our collection is being prepared. Please return soon.</Empty>}
    <div className="template-grid">{query.data?.filter(t=>!category||t.category===category).map(t=><article className="template-card" key={t.id}><Link to={`/templates/${t.templateCode}`}><Image path={t.previewUrl} alt={`${t.templateName} invitation preview`}/><p className="eyebrow">{t.category||'Wedding collection'}</p><h2>{t.templateName}</h2><span className="text-link">Explore this design <span aria-hidden="true">↗</span></span></Link></article>)}</div>
  </>;
}
export function TemplateDetail(){const {code=''}=useParams();const query=useQuery({queryKey:['templates'],queryFn:api.templates});const template=query.data?.find(t=>t.templateCode===code);return <><Link to="/templates" className="back-link">← All designs</Link>{query.isPending?<Loading/>:template?<div className="split"><Image path={template.previewUrl} alt={template.templateName}/><div><p className="eyebrow">{template.category||'The collection'}</p><h1>{template.templateName}</h1><p className="lede">Your names, your moment, beautifully brought together.</p><Link className="button" to={`/invitations/new?template=${encodeURIComponent(template.templateCode)}`}>Make it yours</Link><p>Preview uses sample details. Your invitation is generated with your wedding information.</p></div></div>:<Empty>This design is unavailable. <Link to="/templates">Explore active designs.</Link></Empty>}<Alert error={query.error}/></>;}
