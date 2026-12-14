import {createHmac,randomUUID} from 'node:crypto';
import {writeFile} from 'node:fs/promises';
import {expect,test,type APIRequestContext,type Page} from '@playwright/test';

test.skip(process.env.E2E_BILLING_FAKE!=='true','Requires the isolated fake-gateway fixture');

const secret='local-fixture-callback-key';

async function signIn(page:Page,actor:{login:string;password:string},hindi=false){
  await page.getByLabel(hindi?'ईमेल पता':'Email address').fill(actor.login);
  await page.getByLabel(hindi?'पासवर्ड':'Password',{exact:true}).fill(actor.password);
  await page.getByRole('button',{name:hindi?'साइन इन':'Sign in',exact:true}).click();
}

async function reviewedCard(request:APIRequestContext){
  const actor={login:`billing-${randomUUID()}@example.test`,password:`${randomUUID()}Aa9!`};
  const register=await request.post('/api/v1/auth/register',{data:{...actor,displayName:'Synthetic checkout',phoneNumber:`62${Date.now()}`}});
  expect(register.status()).toBe(201);
  const logged=await request.post('/api/v1/auth/login',{data:actor});
  const headers={Authorization:'Bearer '+(await logged.json()).accessToken};
  const root='/api/v1/studio/drafts';
  const draft=await (await request.post(root,{headers})).json();
  const payload={...draft.payload,cardTemplate:'ROYAL_GOLD',bride:'Anaya Sharma',groom:'Kabir Dev',
    date:'2099-02-15',venue:'Gulmohar Courtyard',city:'Jaipur'};
  const saved=await request.put(`${root}/${draft.id}`,{headers,data:{revision:0,step:'review',payload}});
  expect(saved.status()).toBe(200);
  return {actor,headers,root,draft:await saved.json()};
}

test('signed fake webhook settles without a browser callback and rejects changed bytes',async({request})=>{
  test.setTimeout(60000);
  const {headers,root,draft}=await reviewedCard(request);
  const route=`${root}/${draft.id}`;
  const preview=await request.post(route+'/preview',{headers,data:{revision:draft.revision}});
  expect(preview.status()).toBe(200);
  const catalog=await (await request.get('/api/v1/packages')).json();
  const plan=catalog.packages.find((item:{code:string})=>item.code==='ESSENTIAL');
  const reserved=await request.post('/api/v1/orders',{headers:{...headers,'Idempotency-Key':randomUUID()},
    data:{draft:draft.id,revision:draft.revision,fingerprint:(await preview.json()).fingerprint,
      packageCode:plan.code,packageVersion:plan.version}});
  expect(reserved.status()).toBe(200);
  const order=await reserved.json();
  const external=order.checkout.providerOrder;
  const payment=external.replace('order_','pay_browser');
  const body=JSON.stringify({event:'payment.captured',payload:{payment:{entity:{id:payment,order_id:external}}}});
  const event=randomUUID();
  const sign=(raw:string)=>createHmac('sha256','local-fixture-webhook-key').update(raw).digest('hex');
  const send=(raw:string,signature:string)=>request.post('/api/v1/webhooks/razorpay',{
    headers:{'Content-Type':'application/json','X-Razorpay-Event-Id':event,'X-Razorpay-Signature':signature},
    data:Buffer.from(raw),
  });
  expect((await send(body+' ',sign(body))).status()).toBe(400);
  const detail=async()=>(await request.get('/api/v1/orders/'+order.id,{headers})).json();
  expect((await detail()).order.state).toBe('CHECKOUT_READY');
  for(const delivery of await Promise.all([send(body,sign(body)),send(body,sign(body))])){
    expect(delivery.status()).toBe(204);
  }
  expect((await send(body+' ',sign(body+' '))).status()).toBe(409);
  await expect.poll(async()=>(await detail()).order.state,{timeout:40000}).toBe('PAID');
  expect((await detail()).attempts).toEqual([{reference:payment,state:'CAPTURED',refundedMinor:0}]);
  expect((await (await request.get(route+'/entitlements',{headers})).json()).capabilities).toEqual(['CARD']);
});

test('fake test checkout cancels, resumes, verifies and generates one paid card',async({page,request},info)=>{
  test.setTimeout(90000);
  const {actor,headers,root,draft}=await reviewedCard(request);
  const portal=`/checkout/${draft.id}`;
  const script=await request.get(portal);
  expect(script.headers()['content-security-policy']).toContain('https://checkout.razorpay.com');
  await page.route('https://checkout.razorpay.com/v1/checkout.js',route=>route.fulfill({contentType:'application/javascript',body:
    `window.Razorpay = class {
      constructor(options) { this.options=options; }
      on() {}
      open() {
        const dialog=document.createElement('dialog');
        const text=document.createElement('h2');text.textContent='Simulated payment provider';
        const cancel=document.createElement('button');cancel.textContent='Close simulated checkout';
        const pay=document.createElement('button');pay.textContent='Confirm simulated capture';
        dialog.append(text,cancel,pay);document.body.append(dialog);dialog.showModal();
        cancel.onclick=()=>{dialog.close();dialog.remove();this.options.modal.ondismiss();};
        pay.onclick=()=>{
          dialog.close();dialog.remove();
          const id=this.options.order_id.replace('order_','pay_browser');
          fetch('/fixture-callback-signature?order='+this.options.order_id).then(result=>result.text()).then(signature=>
            this.options.handler({razorpay_payment_id:id,razorpay_signature:signature}));
        };
      }
    };`}));
  await page.route('**/fixture-callback-signature?order=*',route=>{
    const order=new URL(route.request().url()).searchParams.get('order')!;
    const id=order.replace('order_','pay_browser');
    return route.fulfill({contentType:'text/plain',body:createHmac('sha256',secret).update(order+'|'+id).digest('hex')});
  });
  await page.setViewportSize({width:1440,height:1000});
  await page.goto(`/invitations/studio/${draft.id}/review`);
  await signIn(page,actor);
  await page.getByRole('button',{name:'Prepare private preview'}).click();
  await page.getByRole('link',{name:'Compare packages and checkout'}).click();
  await expect(page.getByRole('heading',{name:'Choose a wedding package'})).toBeVisible();
  await expect(page.getByRole('heading',{name:'Essential'})).toBeVisible();
  await page.screenshot({path:info.outputPath('payment-desktop.png'),fullPage:true});
  await page.setViewportSize({width:390,height:844});
  await page.getByLabel('App language').selectOption('hi');
  await expect(page.getByRole('heading',{name:'विवाह पैकेज चुनें'})).toBeVisible();
  await page.screenshot({path:info.outputPath('payment-mobile.png'),fullPage:true});
  await page.getByRole('combobox').first().selectOption('en');
  await page.getByRole('button',{name:'Select Essential'}).click();
  await expect(page.getByText('Ready for payment',{exact:true})).toBeVisible();
  const openCheckout=()=>page.getByRole('button',{name:/Pay .* in test mode/}).click();
  await openCheckout();
  await page.getByRole('button',{name:'Close simulated checkout'}).click();
  await expect(page.getByText('Checkout closed. You can reopen this order.')).toBeVisible();
  await page.reload();
  await signIn(page,actor);
  await expect(page.getByText('Ready for payment',{exact:true})).toBeVisible();
  await openCheckout();
  await page.getByRole('button',{name:'Confirm simulated capture'}).click();
  await expect(page.getByText('Paid',{exact:true})).toBeVisible();
  await page.screenshot({path:info.outputPath('payment-receipt.png'),fullPage:true});
  await page.getByRole('link',{name:'Continue in Studio'}).click();
  await page.getByRole('button',{name:'Prepare private preview'}).click();
  page.once('dialog',dialog=>dialog.accept());
  await page.getByRole('button',{name:'Generate invitation',exact:true}).click();
  await expect(page.getByRole('button',{name:'Download PNG'})).toBeVisible();
  const generated=await (await request.get(`${root}/${draft.id}`,{headers})).json();
  expect(generated.invitationId).toBeTruthy();
  expect((await request.get(`/api/v1/invitations/${generated.invitationId}/pdf`,{headers})).status()).toBe(200);
  await page.getByRole('link',{name:'Orders & payments',exact:true}).click();
  await page.getByRole('button',{name:'Payment attempts'}).click();
  await expect(page.getByText(/Captured/)).toBeVisible();
  const history=await (await request.get('/api/v1/orders',{headers})).json();
  expect(history.orders).toHaveLength(1);
  const receipt=history.orders[0];
  await writeFile(info.outputPath('synthetic-payment-receipt.json'),JSON.stringify({
    fixture:'FAKE_TEST',reference:receipt.id,packageCode:receipt.packageCode,amount:receipt.amount,currency:receipt.currency,
    state:receipt.state,fulfillment:receipt.fulfillment,paidAt:receipt.paidAt,
  },null,2));
});

