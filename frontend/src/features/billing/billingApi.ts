import {request} from '../../api/client';

export type Capability='CARD'|'VIDEO'|'PREMIUM_TEMPLATE'|'PERSONALIZATION'|'WEBSITE'|'RSVP';
export type Plan={code:'ESSENTIAL'|'PREMIUM'|'ROYAL'|'BESPOKE';version:number;amount:number|null;currency:'INR';hostingDays:number;capabilities:Capability[];manual:boolean};
export type OrderState='CREATED'|'CHECKOUT_READY'|'PENDING'|'PAID'|'REVIEW_REQUIRED';
export type Checkout={key:string;providerOrder:string;amount:number;currency:'INR'};
export type Order={id:string;draft:string;packageCode:Plan['code'];packageVersion:number;amount:number;currency:'INR';
  hostingDays:number;state:OrderState;needsReview:boolean;fulfillment:'DRAFT'|'SUBMITTING'|'SUBMITTED'|'DISCARDED';
  invitationId:number|null;createdAt:string;paidAt:string|null;checkout:Checkout|null};
export type Attempt={reference:string;state:'CREATED'|'AUTHORIZED'|'CAPTURED'|'FAILED'|'REFUNDED';refundedMinor:number};
const draftPath=(id:string)=>'/api/v1/studio/drafts/'+encodeURIComponent(id);
export const billingApi={
  packages:()=>request<{checkoutAvailable:boolean;packages:Plan[]}>('/api/v1/packages'),
  entitlements:(id:string)=>request<{required:boolean;capabilities:Capability[]}>(draftPath(id)+'/entitlements',{auth:true}),
  draftOrder:(id:string)=>request<{order:Order|null}>(draftPath(id)+'/order',{auth:true}),
  order:(id:string)=>request<{order:Order;attempts:Attempt[]}>('/api/v1/orders/'+encodeURIComponent(id),{auth:true}),
  history:(page:number)=>request<{orders:Order[];hasMore:boolean}>('/api/v1/orders?page='+page,{auth:true}),
  start:(draft:string,plan:Plan,revision:number,fingerprint:string,key:string)=>request<Order>('/api/v1/orders',{
    auth:true,method:'POST',headers:{'Idempotency-Key':key},
    body:{draft,packageCode:plan.code,packageVersion:plan.version,revision,fingerprint},
  }),
  verify:(id:string,paymentId:string,signature:string)=>request<Order>('/api/v1/orders/'+encodeURIComponent(id)+'/verify',{
    auth:true,method:'POST',body:{paymentId,signature},
  }),
};

