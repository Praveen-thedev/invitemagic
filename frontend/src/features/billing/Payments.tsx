import {useRef,useState} from 'react';
import {useQuery,useQueryClient} from '@tanstack/react-query';
import {Link,useNavigate,useParams} from 'react-router-dom';
import {Alert,Heading,Loading,useAction} from '../../components/UI';
import {useLocale,type Language} from '../../i18n/locale';
import {billingApi,type Access,type Feature,type Offer,type Verified} from './billingApi';
import {studioPath} from '../studio/studioApi';

type CheckoutOptions = {
  key:string; amount:number; currency:string; order_id:string; name:string;
  handler:(result:Verified)=>void; modal:{ondismiss:()=>void};
};
type CheckoutConstructor = new(options:CheckoutOptions)=>{open:()=>void};
type CheckoutWindow = Window & {Razorpay?:CheckoutConstructor};
let checkoutScript:Promise<CheckoutConstructor>|undefined;

function loadCheckout():Promise<CheckoutConstructor> {
  const provider=window as CheckoutWindow;
  if(provider.Razorpay)return Promise.resolve(provider.Razorpay);
  if(checkoutScript)return checkoutScript;
  checkoutScript=new Promise<CheckoutConstructor>((resolve,reject)=>{
    const script=document.createElement('script');
    script.src='https://checkout.razorpay.com/v1/checkout.js';
    script.referrerPolicy='no-referrer';
    const timeout=window.setTimeout(fail,15000);
    function fail(){
      window.clearTimeout(timeout);
      script.remove();
      checkoutScript=undefined;
      reject(new Error());
    }
    script.onload=()=>{
      window.clearTimeout(timeout);
      if(provider.Razorpay)resolve(provider.Razorpay);
      else fail();
    };
    script.onerror=fail;
    document.head.append(script);
  });
  return checkoutScript;
}

function money(amount:number,language:Language) {
  return new Intl.NumberFormat(language==='hi'?'hi-IN':'en-IN',{style:'currency',currency:'INR'}).format(amount/100);
}

export function ProjectPurchase({access,required,draft,save}:{access:Access;required:Feature[];
  draft:string;save:()=>Promise<number>}) {
  const {t,language}=useLocale();
  const action=useAction();
  const navigate=useNavigate();
  const key=useRef<{offer:string;key:string}|null>(null);
  const [selected,setSelected]=useState<Offer|null>(null);
  const offers=useQuery({queryKey:['billing-packages'],queryFn:billingApi.offers,enabled:access.access.checkoutEnabled&&!access.order});
  if(access.order)return <section className="notice">
    <p>{t(access.order.status==='PAID'?'billing.paid':'billing.orderExists')}</p>
    {access.order.status==='PAID'&&!required.every(feature=>access.access.features.includes(feature))&&
      <p>{t('billing.adjustDesign')}</p>}
    <Link to={`/orders/${access.order.id}`}>{t('billing.viewOrder')}</Link>
  </section>;
  if(!access.access.checkoutEnabled)return <p role="status">{t('billing.paused')}</p>;
  return <section aria-label={t('billing.choose')}>
    <h3>{t('billing.choose')}</h3>
    <p>{t('billing.test')}</p>
    <Alert error={offers.error||action.error}/>
    {offers.isPending&&<Loading/>}
    {offers.data?.packages.map(offer=><div key={offer.code} className="notice">
      <strong>{t(`billing.${offer.code}`)} · {money(offer.amount,language)}</strong>
      <p>{offer.features.map(feature=>t(feature==='PREMIUM'?'billing.featurePremium':`billing.${feature}`)).join(' · ')}</p>
      {offer.hostingDays>0&&<p>{t('billing.hosting',{days:offer.hostingDays})}</p>}
      <button type="button" aria-pressed={selected?.code===offer.code}
        disabled={action.pending||!required.every(feature=>offer.features.includes(feature))||
          (offer.features.includes('VIDEO')&&!offers.data.videoAvailable)}
        onClick={()=>setSelected(offer)}>{t('billing.select',{name:t(`billing.${offer.code}`)})}</button>
    </div>)}
    {selected&&<button type="button" className="button" disabled={action.pending} onClick={()=>void action.run(async()=>{
      const revision=await save();
      const identity=`${selected.code}/${selected.version}`;
      if(key.current?.offer!==identity)key.current={offer:identity,key:crypto.randomUUID()};
      const order=await billingApi.create(draft,revision,selected,key.current.key);
      navigate(`/orders/${order.id}`);
    })}>{t('billing.confirm',{amount:money(selected.amount,language)})}</button>}
  </section>;
}

const orderPattern=/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;

export function OrderPage() {
  const {orderId=''}=useParams();
  const {t,language}=useLocale();
  const cache=useQueryClient();
  const action=useAction();
  const [message,setMessage]=useState<'billing.closed'|'billing.checking'|'billing.unavailable'|null>(null);
  const [opened,setOpened]=useState(false);
  const query=useQuery({queryKey:['billing-order',orderId],queryFn:()=>billingApi.order(orderId),enabled:orderPattern.test(orderId),
    refetchInterval:state=>state.state.data&&['CREATING','PENDING'].includes(state.state.data.status)?4000:false});
  if(!orderPattern.test(orderId))return <p>{t('ui.thisItemIsUnavailableOrYouDoNot')}</p>;
  if(query.isPending)return <Loading/>;
  if(query.isError)return <Alert error={query.error}/>;
  const order=query.data;
  const draftUrl=studioPath(order.project,order.fulfillment==='DRAFT'?'review':'generation');
  async function pay() {
    if(!order.checkout)return;
    setMessage(null);
    setOpened(true);
    try {
      const Provider=await loadCheckout();
      const checkout=new Provider({
        key:order.checkout.key,amount:order.amount,currency:order.currency,order_id:order.checkout.providerOrder,
        name:'InviteMagic',
        modal:{ondismiss:()=>{setOpened(false);setMessage('billing.closed');void query.refetch();}},
        handler:result=>{
          setOpened(false);setMessage('billing.checking');
          void action.run(async()=>{
            const updated=await billingApi.verify(order.id,result);
            cache.setQueryData(['billing-order',order.id],updated);
            if(updated.status==='PAID')setMessage(null);
            void cache.invalidateQueries({queryKey:['billing-access',order.project]});
          });
        },
      });
      checkout.open();
    } catch {
      setOpened(false);
      setMessage('billing.unavailable');
    }
  }
  return <>
    <Heading title={t('billing.status')}/>
    <section className="panel">
      <p>{t('billing.test')}</p>
      <dl>
        <dt>{t('billing.package')}</dt><dd>{t(`billing.${order.packageCode}`)} · v{order.version}</dd>
        <dt>{t('billing.amount')}</dt><dd>{money(order.amount,language)}</dd>
        <dt>{t('billing.reference')}</dt><dd>{order.id}</dd>
        <dt>{t('billing.status')}</dt><dd role="status">{t(`billing.${order.status}`)}</dd>
        {order.paidAt&&<><dt>{t('billing.received')}</dt><dd>{new Date(order.paidAt).toLocaleString(language)}</dd></>}
        {order.hostingDays>0&&<><dt>{t('billing.website')}</dt><dd>{t('billing.hosting',{days:order.hostingDays})}</dd></>}
      </dl>
      {order.needsReview&&<p role="status">{t('billing.support')}</p>}
      {order.status==='PAID'&&order.fulfillment==='SUBMITTING'&&<p>{t('billing.retryFulfillment')}</p>}
      {order.status==='PAID'&&order.fulfillment==='FAILED'&&<p role="status">{t('billing.failedFulfillment')}</p>}
      {message&&order.status!=='PAID'&&<p role="status">{t(message)}</p>}
      <Alert error={action.error}/>
      <div className="actions">
        {order.checkout&&<button type="button" className="button" disabled={opened||action.pending}
          onClick={()=>void pay()}>{t('billing.open')}</button>}
        <button type="button" onClick={()=>void query.refetch()}>{t('billing.refresh')}</button>
        {order.status==='PAID'&&<Link to={draftUrl}>{t('billing.returnStudio')}</Link>}
        {order.invitationId&&<Link to={`/invitations/${order.invitationId}`}>{t('ui.invitation')}</Link>}
        <Link to="/orders">{t('billing.orders')}</Link>
      </div>
    </section>
  </>;
}

export function OrdersPage() {
  const {t,language}=useLocale();
  const [page,setPage]=useState(0);
  const query=useQuery({queryKey:['billing-history',page],queryFn:()=>billingApi.history(page)});
  return <>
    <Heading title={t('billing.orders')}/>
    <Alert error={query.error}/>
    {query.isPending&&<Loading/>}
    {query.data?.orders.length===0&&<p>{t('billing.empty')}</p>}
    <ul className="studio-drafts">{query.data?.orders.map(order=><li className="panel" key={order.id}>
      <strong>{t(`billing.${order.packageCode}`)}</strong>
      <span>{money(order.amount,language)} · {t(`billing.${order.status}`)}</span>
      <Link to={`/orders/${order.id}`}>{t('billing.viewOrder')} <span>{order.id.slice(0,8)}</span></Link>
    </li>)}</ul>
    {page>0&&<button type="button" onClick={()=>setPage(page-1)}>{t('ui.previous')}</button>}
    {query.data?.hasMore&&<button type="button" onClick={()=>setPage(page+1)}>{t('ui.next')}</button>}
  </>;
}
