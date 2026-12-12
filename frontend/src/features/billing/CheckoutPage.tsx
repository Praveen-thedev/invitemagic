import {useRef,useState} from 'react';
import {useQuery,useQueryClient} from '@tanstack/react-query';
import {Link,useParams} from 'react-router-dom';
import {Alert,Heading,Loading,useAction} from '../../components/UI';
import {api} from '../../api/client';
import {useLocale,translate} from '../../i18n/locale';
import {studioApi,studioPath,type Payload} from '../studio/studioApi';
import {billingApi,type Capability,type Checkout,type Order,type Plan} from './billingApi';
import './billing.css';

type ProviderResult={razorpay_payment_id:string;razorpay_signature:string};
type ProviderInstance={open:()=>void;on:(event:'payment.failed',handler:()=>void)=>void};
type ProviderConstructor=new(options:{
  key:string;order_id:string;amount:number;currency:string;name:string;
  handler:(result:ProviderResult)=>void;modal:{ondismiss:()=>void};
})=>ProviderInstance;

function loadCheckout():Promise<ProviderConstructor>{
  const checkoutWindow=window as Window&{Razorpay?:ProviderConstructor};
  if(checkoutWindow.Razorpay)return Promise.resolve(checkoutWindow.Razorpay);
  return new Promise((resolve,reject)=>{
    const script=document.createElement('script');
    const fail=()=>{script.remove();reject(new Error(translate('billing.checkoutLoad')));};
    const timeout=window.setTimeout(fail,10000);
    script.src='https://checkout.razorpay.com/v1/checkout.js';
    script.referrerPolicy='no-referrer';
    script.onload=()=>{window.clearTimeout(timeout);if(checkoutWindow.Razorpay)resolve(checkoutWindow.Razorpay);else fail();};
    script.onerror=()=>{window.clearTimeout(timeout);fail();};
    document.head.append(script);
  });
}

export function requiredBenefits(payload:Payload,premium:boolean):Capability[]{
  const needs:Capability[]=['CARD'];
  if(premium)needs.push('PREMIUM_TEMPLATE');
  if(payload.format==='BOTH')needs.push('VIDEO');
  const settings=payload.personalization;
  if(settings && (settings.photo || settings.firstFamily?.trim() || settings.secondFamily?.trim() ||
    settings.palette!=='ORIGINAL' || settings.font!=='LORA' || settings.monogram!=='DEFAULT'))needs.push('PERSONALIZATION');
  return needs;
}

function money(amount:number,language:string){
  return new Intl.NumberFormat(language==='hi'?'hi-IN':'en-IN',{style:'currency',currency:'INR'}).format(amount/100);
}

export function CheckoutPage(){
  const {draft:id=''}=useParams();
  const {language,t}=useLocale();
  const cache=useQueryClient();
  const status=useAction();
  const [notice,setNotice]=useState<'billing.cancelled'|'billing.paymentFailed'|null>(null);
  const [modal,setModal]=useState(false);
  const key=useRef<{request:string;value:string}|null>(null);
  const project=useQuery({queryKey:['billing-project',id],queryFn:()=>studioApi.get(id)});
  const plans=useQuery({queryKey:['billing-packages'],queryFn:billingApi.packages});
  const templates=useQuery({queryKey:['templates'],queryFn:api.templates});
  const access=useQuery({queryKey:['billing-access',id],queryFn:()=>billingApi.entitlements(id)});
  const purchase=useQuery({queryKey:['billing-order',id],queryFn:()=>billingApi.draftOrder(id),
    refetchInterval:query=>query.state.data?.order && query.state.data.order.state!=='PAID' && query.state.data.order.state!=='REVIEW_REQUIRED'?5000:false});
  const order=purchase.data?.order;
  const draft=project.data;
  const needs=draft?requiredBenefits(draft.payload,!!templates.data?.find(item=>item.templateCode===draft.payload.cardTemplate)?.family):[];

  function updated(receipt:Order){
    cache.setQueryData(['billing-order',id],{order:receipt});
    if(receipt.state==='PAID')void cache.invalidateQueries({queryKey:['billing-access',id]});
  }

  function reserve(plan:Plan){
    if(!draft?.fingerprint)return;
    const identity=[plan.code,plan.version,draft.revision,draft.fingerprint].join(':');
    if(key.current?.request!==identity)key.current={request:identity,value:crypto.randomUUID()};
    const attempt=key.current.value;
    const fingerprint=draft.fingerprint;
    void status.run(async()=>updated(await billingApi.start(id,plan,draft.revision,fingerprint,attempt)));
  }

  function pay(orderId:string,checkout:Checkout){
    if(!checkout.key.startsWith('rzp_test_'))return;
    setNotice(null);
    void status.run(async()=>{
      const Provider=await loadCheckout();
      const widget=new Provider({key:checkout.key,order_id:checkout.providerOrder,amount:checkout.amount,currency:checkout.currency,
        name:'InviteMagic',modal:{ondismiss:()=>{setModal(false);setNotice('billing.cancelled');void purchase.refetch();}},
        handler:result=>{setModal(false);void status.run(async()=>{
          setNotice(null);
          updated(await billingApi.verify(orderId,result.razorpay_payment_id,result.razorpay_signature));
        });},
      });
      widget.on('payment.failed',()=>{setNotice('billing.paymentFailed');void purchase.refetch();});
      widget.open();
      setModal(true);
    });
  }

  return <>
    <Heading title={t('billing.title')}/>
    <div className="actions billing-nav"><Link to={studioPath(id,'review')}>{t('billing.back')}</Link><Link to="/orders">{t('billing.history')}</Link></div>
    <Alert error={status.error||project.error||access.error||purchase.error||templates.error||plans.error}/>
    {(project.isPending||plans.isPending||access.isPending||purchase.isPending||templates.isPending)&&<Loading/>}
    {notice&&<p role="status">{t(notice)}</p>}
    {order?<section className="panel billing-order" aria-labelledby="billing-order">
      <h2 id="billing-order">{t(`billing.plan.${order.packageCode}`)}</h2>
      <ReceiptSummary order={order}/>
      {order.hostingDays>0&&<p>{t('billing.hosting',{days:order.hostingDays})}</p>}
      {order.state==='PAID'?<p>{t(order.fulfillment==='SUBMITTING'?'billing.recovery':'billing.ready')}</p>:
        <p>{t(order.state==='REVIEW_REQUIRED'?'billing.review':'billing.awaiting')}</p>}
      <div className="actions">
        {order.checkout&&<button type="button" className="button" disabled={modal||status.pending}
          onClick={()=>pay(order.id,order.checkout!)}>{t('billing.pay',{amount:money(order.amount,language)})}</button>}
        {order.state!=='PAID'&&<button type="button" disabled={purchase.isFetching} onClick={()=>void purchase.refetch()}>{t('billing.refresh')}</button>}
        {order.state==='PAID'&&<Link className="button" to={studioPath(id,order.fulfillment==='DRAFT'?'review':'generation')}>{t('billing.continue')}</Link>}
      </div>
    </section>:draft&&access.data&&plans.data&&!purchase.isPending&&<>
      {!access.data.required?<p>{t('billing.grandfathered')}</p>:<>
        <p>{t('billing.testTerms')}</p>
        {!draft.fingerprint&&<p role="status">{t('billing.previewFirst')}</p>}
        {!plans.data.checkoutAvailable&&<p role="status">{t('billing.closed')}</p>}
        <div className="billing-plans">
          {plans.data.packages.map(plan=>{
            const fits=needs.every(item=>plan.capabilities.includes(item));
            return <article key={plan.code} className="panel billing-plan">
              <h2>{t(`billing.plan.${plan.code}`)}</h2>
              <p className="billing-price">{plan.amount===null?t('billing.quotation'):money(plan.amount,language)}</p>
              {plan.capabilities.length>0&&<ul>{plan.capabilities.map(feature=><li key={feature}>{t(`billing.cap.${feature}`)}</li>)}</ul>}
              {plan.hostingDays>0&&<p>{t('billing.hosting',{days:plan.hostingDays})}</p>}
              {plan.manual?<p>{t('billing.manual')}</p>:<>
                {!fits&&<p>{t('billing.ineligible')}</p>}
                <button type="button" className="button" disabled={!fits||!draft.fingerprint||!plans.data!.checkoutAvailable||status.pending}
                  onClick={()=>reserve(plan)}>{t('billing.select',{package:t(`billing.plan.${plan.code}`)})}</button>
              </>}
            </article>;
          })}
        </div>
      </>}
    </>}
  </>;
}

function ReceiptSummary({order}:{order:Order}){
  const {t,language}=useLocale();
  return <dl className="billing-receipt">
    <dt>{t('billing.status')}</dt><dd role="status">{t(`billing.state.${order.state}`)}</dd>
    <dt>{t('billing.total')}</dt><dd>{money(order.amount,language)}</dd>
    <dt>{t('billing.reference')}</dt><dd><code>{order.id}</code></dd>
    {order.paidAt&&<><dt>{t('billing.paidDate')}</dt><dd><time dateTime={order.paidAt}>{new Date(order.paidAt).toLocaleString(language)}</time></dd></>}
    {order.needsReview&&order.state==='PAID'&&<><dt>{t('billing.status')}</dt><dd>{t('billing.review')}</dd></>}
  </dl>;
}

function OrderRecord({order}:{order:Order}){
  const {t,language}=useLocale();
  const [expanded,setExpanded]=useState(false);
  const detail=useQuery({queryKey:['billing-detail',order.id],enabled:expanded,queryFn:()=>billingApi.order(order.id)});
  return <article className="panel billing-order">
    <h2>{t(`billing.plan.${order.packageCode}`)}</h2>
    <ReceiptSummary order={order}/>
    <div className="actions">
      <Link to={`/checkout/${order.draft}`}>{t('billing.open')}</Link>
      {order.invitationId&&<Link to={`/invitations/${order.invitationId}`}>{t('ui.openInvitation')}</Link>}
      <button type="button" aria-expanded={expanded} onClick={()=>setExpanded(!expanded)}>{t('billing.attempts')}</button>
    </div>
    {expanded&&<div>
      <Alert error={detail.error}/>
      {detail.isPending&&<Loading/>}
      {detail.data?.attempts.length===0&&<p>{t('billing.noAttempts')}</p>}
      {detail.data?.attempts.map(attempt=><p key={attempt.reference}>
        <code>{attempt.reference}</code> · {t(`billing.attempt.${attempt.state}`)}
        {attempt.refundedMinor>0&&` · ${t('billing.refunded',{amount:money(attempt.refundedMinor,language)})}`}
      </p>)}
    </div>}
  </article>;
}

export function OrderHistory(){
  const {t}=useLocale();
  const [page,setPage]=useState(0);
  const orders=useQuery({queryKey:['billing-history',page],queryFn:()=>billingApi.history(page)});
  return <>
    <Heading title={t('billing.history')}/>
    <Alert error={orders.error}/>
    {orders.isPending&&<Loading/>}
    {orders.data?.orders.length===0&&<p>{t('billing.empty')}</p>}
    <div className="billing-history">{orders.data?.orders.map(order=><OrderRecord key={order.id} order={order}/>)}</div>
    {(page>0||orders.data?.hasMore)&&<div className="actions">
      <button type="button" disabled={page===0} onClick={()=>setPage(page-1)}>{t('ui.previous')}</button>
      <button type="button" disabled={!orders.data?.hasMore} onClick={()=>setPage(page+1)}>{t('ui.next')}</button>
    </div>}
  </>;
}

