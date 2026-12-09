import {request} from '../../api/client';

export type Feature = 'CARD'|'VIDEO'|'PREMIUM'|'PERSONALIZE'|'WEBSITE'|'RSVP';
type PackageCode = 'ESSENTIAL'|'PREMIUM'|'ROYAL';
export type Offer = {code:PackageCode; version:number; amount:number; currency:'INR'; features:Feature[]; hostingDays:number};
export type Order = {
  id:string; project:string; packageCode:PackageCode; version:number; amount:number; currency:'INR';
  hostingDays:number; status:'CREATING'|'CHECKOUT_READY'|'PENDING'|'PAID'|'REVIEW_REQUIRED';
  checkout:{key:string;providerOrder:string}|null; createdAt:string; paidAt:string|null;
  invitationId:number|null; fulfillment:'DRAFT'|'SUBMITTING'|'SUBMITTED'|'FAILED'; needsReview:boolean;
};
export type Access = {access:{purchaseRequired:boolean;checkoutEnabled:boolean;features:Feature[]};order:Order|null};
export type Verified = {razorpay_order_id:string;razorpay_payment_id:string;razorpay_signature:string};
export const billingApi = {
  offers:()=>request<{checkoutEnabled:boolean;videoAvailable:boolean;packages:Offer[]}>('/api/v1/packages'),
  project:(id:string)=>request<Access>(`/api/v1/studio/drafts/${id}/entitlements`,{auth:true}),
  create:(project:string,revision:number,offer:Offer,key:string)=>request<Order>('/api/v1/orders',{
    auth:true,method:'POST',headers:{'Idempotency-Key':key},
    body:{project,revision,packageCode:offer.code,version:offer.version},
  }),
  order:(id:string)=>request<Order>(`/api/v1/orders/${id}`,{auth:true}),
  history:(page:number)=>request<{orders:Order[];hasMore:boolean}>(`/api/v1/orders?page=${page}`,{auth:true}),
  verify:(id:string,result:Verified)=>request<Order>(`/api/v1/orders/${id}/verify`,{
    auth:true,method:'POST',body:{
      razorpay_order_id:result.razorpay_order_id,
      razorpay_payment_id:result.razorpay_payment_id,
      razorpay_signature:result.razorpay_signature,
    },
  }),
};
