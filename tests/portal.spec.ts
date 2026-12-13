import { test, expect, type Page } from '@playwright/test';
import {spawn, type ChildProcess} from 'node:child_process';
import {randomUUID} from 'node:crypto';
import {createServer} from 'node:net';
import {once} from 'node:events';

let app: ChildProcess;
let base: string;
let resetLink = '';
const password = randomUUID();
const admin = 'qa-admin@example.org';

test.beforeAll(async () => {
  const socket = createServer();
  socket.listen(0, '127.0.0.1');
  await once(socket, 'listening');
  const address = socket.address();
  if (!address || typeof address === 'string') throw Error('No test port');
  const port = String(address.port);
  base = 'http://127.0.0.1:' + port;
  await new Promise<void>(resolve => socket.close(() => resolve()));
  app = spawn('java', ['-jar', 'surplus-plate/build/surplus-plate-0.1.0.jar', '--server'], {
    windowsHide:true, env:{...process.env, SERVER_PORT:port, SERVER_ADDRESS:'127.0.0.1', PUBLIC_URL:base,
      DATABASE_URL:'jdbc:h2:mem:browser;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE', DATABASE_USER:'sa', DATABASE_PASSWORD:'',
      ADMIN_EMAIL:admin, ADMIN_PASSWORD:password, SPRING_PROFILES_ACTIVE:'dev', RESEND_API_KEY:''}
  });
  app.stdout?.on('data', chunk => {
    const link = String(chunk).match(/Development password reset link: (http[^\s]+)/);
    if (link) resetLink = link[1];
  });
  await expect.poll(async () => {
    if (app.exitCode !== null) throw Error('Test app exited ' + app.exitCode);
    return fetch(base + '/actuator/health').then(r => r.status).catch(() => 0);
  }, {timeout:60000}).toBe(200);
});
test.afterAll(() => app?.kill());

async function login(page: Page, email: string, secret: string) {
  await page.goto(base + '/login');
  await page.getByLabel('Email').fill(email);
  await page.locator('[name=password]').fill(secret);
  await page.getByRole('button',{name:'Sign in'}).click();
  await expect(page).toHaveURL(base + '/dashboard');
}

test('donor registration, review, recovery and responsive pages', async ({browser}) => {
  const donor = await browser.newPage();
  const reviewer = await browser.newPage();
  const failures: string[] = [];
  for (const page of [donor,reviewer]) {
    page.on('pageerror', err => failures.push(err.message));
    page.on('console', msg => { if (msg.type() === 'error') failures.push(msg.text()); });
    page.on('requestfailed', req => failures.push(req.url()));
    page.on('response', res => { if (res.status() >= 400) failures.push(res.status() + ' ' + res.url()); });
  }
  await donor.goto(base+'/dashboard');
  await expect(donor).toHaveURL(base+'/login');
  await expect(donor.locator('[name=password]')).toHaveValue('');
  await expect(donor.locator('[name=password]')).toHaveAttribute('autocomplete','current-password');
  const email = randomUUID()+'@example.org';
  await donor.goto(base+'/register');
  await expect(donor.locator('[name=password]')).toHaveValue('');
  await donor.locator('[name=name]').fill('Test Kitchen');
  await donor.locator('[name=email]').fill(email);
  await donor.locator('[name=password]').fill(password);
  await donor.getByRole('button',{name:'Show password'}).click();
  await expect(donor.locator('[name=password]')).toHaveAttribute('type','text');
  await donor.locator('[name=phone]').fill('5550100');
  await donor.locator('[name=address]').fill('Test street');
  await donor.locator('[name=credential]').fill('Kitchen licence');
  await donor.getByRole('button',{name:'Create account'}).click();
  await expect(donor).toHaveURL(base+'/login');
  await login(donor,email,password);
  await expect(donor.locator('main strong')).toHaveText('Pending');
  await login(reviewer,admin,password);
  for (const width of [375,768,1440]) {
    for (const [page,path] of [[donor,'/'],[donor,'/login'],[donor,'/register'],[donor,'/forgot-password'],
          [donor,'/reset-password'],[donor,'/dashboard'],[reviewer,'/admin/dashboard']] as const) {
      await page.setViewportSize({width,height:850});
      await page.goto(base+path);
      await expect(page.locator('h1').first()).toBeVisible();
      await page.evaluate(() => document.fonts.ready);
      expect(await page.evaluate(() => document.documentElement.scrollWidth), path + " " + await page.locator("body *").evaluateAll(els => els.filter(el => el.getBoundingClientRect().right > innerWidth + 1).slice(0,8).map(el => el.className).join(", "))).toBeLessThanOrEqual(width);
      expect((await page.locator('body').evaluate(el => getComputedStyle(el).getPropertyValue('--primary'))).trim()).toBeTruthy();
    }
  }
  const card = reviewer.locator('.review-form');
  await card.getByRole('button',{name:'Approve'}).click();
  await expect(reviewer.getByText('Account approved.',{exact:true})).toBeVisible();
  await expect(reviewer.getByRole('link',{name:'Pending (0)'})).toBeVisible();
  await reviewer.getByRole('link',{name:'Approved (1)'}).click();
  await reviewer.reload();
  await expect(reviewer.getByText(email,{exact:false})).toBeVisible();
  await donor.reload();
  await expect(donor.locator('main strong')).toHaveText('Approved');
  await expect(donor.getByText(/rescue history|your notifications|activity log/i)).toHaveCount(0);
  await donor.getByRole('button',{name:'Sign out'}).click();
  await donor.getByRole('link',{name:'Forgot password?'}).click();
  await donor.getByLabel('Email').fill(email);
  await donor.getByRole('button',{name:'Send reset link'}).click();
  await expect(donor.getByText('If the email exists, a reset link has been sent.')).toBeVisible();
  await expect.poll(() => resetLink).toContain(base+'/reset-password?token=');
  await donor.goto(resetLink);
  const replacement = randomUUID();
  await donor.locator('[name=password]').fill(replacement);
  await donor.locator('[name=confirmation]').fill(replacement);
  await donor.getByRole('button',{name:'Reset password'}).click();
  await expect(donor).toHaveURL(base+'/login');
  await login(donor,email,replacement);
  expect(failures).toEqual([]);
  await donor.close();
  await reviewer.close();
});

test('failed review can be retried, double submission records one rejection', async ({browser}) => {
  const donor = await browser.newPage();
  const reviewer = await browser.newPage();
  const email = randomUUID()+'@example.org';
  await donor.goto(base+'/register');
  for (const [key,val] of Object.entries({email,password,name:'Second Kitchen',phone:'5550101',address:'Second street',credential:'Licence pending'}))
    await donor.locator('[name='+key+']').fill(val);
  await donor.getByRole('button',{name:'Create account'}).click();
  await expect(donor).toHaveURL(base+'/login');
  await login(donor,email,password);
  await login(reviewer,admin,password);
  const form = reviewer.locator('.review-form');
  await form.locator('[name=reason]').fill('Please supply a current licence.');
  await reviewer.route('**/admin/accounts/*/review', route => route.abort(), {times:1});
  const reject = form.locator('button[value=REJECTED]');
  await reject.click();
  await expect(reviewer.getByRole('alert')).toContainText('could not be confirmed');
  await expect(reject).toBeEnabled();
  await reviewer.reload();
  await expect(reviewer.getByText(email,{exact:false})).toBeVisible();
  await form.locator('[name=reason]').fill('Please supply a current licence.');
  let requests = 0;
  let release!: () => void;
  const hold = new Promise<void>(resolve => release = resolve);
  await reviewer.route('**/admin/accounts/*/review', async route => {
    requests++;
    await hold;
    await route.continue();
  });
  await reject.evaluate(button => { (button as HTMLButtonElement).click(); (button as HTMLButtonElement).click(); });
  await expect(reject).toBeDisabled();
  await expect(form.getByRole('button',{name:'Approve'})).toBeDisabled();
  release();
  await expect(reviewer.getByText('Account rejected.',{exact:true})).toBeVisible();
  expect(requests).toBe(1);
  await reviewer.getByRole('link',{name:'Rejected (1)'}).click();
  await reviewer.reload();
  await expect(reviewer.getByText(email,{exact:false})).toBeVisible();
  await donor.reload();
  await expect(donor.locator('main strong')).toHaveText('Rejected');
  await expect(donor.getByText('Please supply a current licence.')).toBeVisible();
  await donor.getByRole('button',{name:'Sign out'}).click();
  await login(donor,email,password);
  await expect(donor.locator('main strong')).toHaveText('Rejected');
  await donor.close();
  await reviewer.close();
});

async function cycleLanguages(page: Page) {
  const url = page.url();
  const sample = await page.evaluate(() => {
    const picker = document.querySelector<HTMLSelectElement>('[data-language-picker]')!;
    const root = document.body;
    const control = document.querySelector<HTMLInputElement>('main input:not([type=hidden])');
    const value = control?.value;
    const titles = new Set<string>();
    const durations: number[] = [];
    const slow: string[] = [];
    for (const tag of ['kn','hi','en','hi','kn','en']) {
      const start = performance.now();
      picker.value = tag;
      picker.dispatchEvent(new Event('change', {bubbles:true}));
      const handled = performance.now();
      // Force layout so recorded time includes applying the translated controls.
      void document.documentElement.offsetHeight;
      durations.push(performance.now()-start);
      if(durations.at(-1)!>50)slow.push(tag+' handler '+(handled-start).toFixed(1)+' ms, with layout '+durations.at(-1)!.toFixed(1)+' ms');
      if (document.documentElement.lang !== tag || document.documentElement.dir !== 'ltr') throw Error('Wrong document locale');
      if (document.body !== root || !picker.isConnected || (control && (!control.isConnected || control.value !== value)))
        throw Error('Switch replaced mounted controls');
      titles.add(document.title);
    }
    return {max:Math.max(...durations), titles:titles.size, slow};
  });
  if(sample.slow.length)console.log(new URL(url).pathname, sample.slow.join(', '));
  expect(page.url()).toBe(url);
  expect(sample.titles).toBe(3);
  return sample.max;
}

test('switch languages in place on every page through reservation, pickup and delivery', async ({browser}) => {
  test.setTimeout(180000);
  const errors:string[] = [];
  const times:number[] = [];
  const donor=await browser.newPage(), ngo=await browser.newPage(), volunteer=await browser.newPage(), reviewer=await browser.newPage();
  for (const page of [donor,ngo,volunteer,reviewer]) {
    page.on('pageerror',e=>errors.push(e.message));
    page.on('console',m=>{if(m.type()==='warning' || m.type()==='error')errors.push(m.text());});
  }
  async function visit(page:Page,path:string) {
    await page.goto(base+path);
    times.push(await cycleLanguages(page));
  }
  async function post(page:Page,path:string,form:Record<string,string>) {
    const csrf=(await (await page.request.get(base+'/desktop/session')).json()).csrf;
    const result=await page.request.post(base+path,{form,headers:{'X-CSRF-TOKEN':csrf},maxRedirects:0});
    expect([200,302,303],path).toContain(result.status());
    return result.headers().location;
  }
  await visit(donor,'/');
  await visit(donor,'/login');
  await donor.context().setOffline(true);
  const fallback = await donor.evaluate(() => {
    const catalog=window.surplusCatalog;
    const original=catalog.kn;
    delete catalog.kn;
    try {
      window.SurplusI18n.select('kn');
      return document.querySelector('main h1')?.textContent;
    } finally {
      catalog.kn=original;
      window.SurplusI18n.select('en');
    }
  });
  expect(fallback).toBe('Welcome back');
  times.push(await cycleLanguages(donor));
  await donor.context().setOffline(false);
  await visit(donor,'/forgot-password');
  await visit(donor,'/reset-password');
  await visit(donor,'/register');
  await donor.locator('[name=name]').fill('Food');
  await donor.locator('input[name=password]').fill('short');
  await donor.locator('#lang-select').selectOption('kn');
  await expect(donor.locator('input[name=password]')).toHaveValue('short');
  expect(await donor.locator('[name=password]').evaluate(e=>(e as HTMLInputElement).validationMessage)).toMatch(/[\u0c80-\u0cff]/);
  await donor.locator('button[aria-pressed]').click();
  await expect(donor.locator('[name=password]')).toHaveAttribute('type','text');
  await donor.reload();
  await expect(donor.locator('html')).toHaveAttribute('lang','kn');
  const persisted=await browser.newContext({storageState:await donor.context().storageState()});
  const restored=await persisted.newPage();await restored.goto(base+'/login');
  await expect(restored.locator('#lang-select')).toHaveValue('kn');await persisted.close();
  await donor.locator('#lang-select').selectOption('en');
  await login(reviewer,admin,password);
  for(const [role,page] of [['DONOR',donor],['NGO',ngo],['VOLUNTEER',volunteer]] as const) {
    const email=randomUUID()+'@example.org';
    await post(page,'/register',{email,password,name:role+' locale',role,phone:'55501',address:'Test centre',credential:'Registration'});
    await login(page,email,password);
    if(role!=='VOLUNTEER') {
      await visit(reviewer,'/admin/dashboard');
      const review=reviewer.locator('.portal-card').filter({hasText:email}).locator('form');
      await review.locator('button[value=VERIFIED]').click();
      await expect(review).toHaveCount(0);
    }
    await visit(page,'/dashboard');
  }
  await visit(donor,'/donations/manage');await visit(donor,'/donations/new');
  const instant=(delta:number)=>new Date(Date.now()+delta+19800000).toISOString().slice(0,16);
  const batch={title:'Food',category:'Cooked',portions:'12',storage:'Keep hot',allergens:'Milk',preparedAt:instant(-600000),
    expiresAt:instant(7200000),address:'Pickup centre',temperature:'60',packaging:'Sealed'};
  await post(donor,'/donations/save',batch);
  const data=await (await donor.request.get(base+'/desktop/workspace')).json();
  const id=data.food.find((row:{title:string})=>row.title==='Food').id;
  await visit(donor,'/donations/'+id+'/edit');
  await donor.locator('#lang-select').selectOption('kn');
  await expect(donor.locator('[name=title]')).toHaveValue('Food');
  await donor.locator('form[action$="/donations/save"] button').click();
  await donor.waitForURL('**/dashboard');
  await visit(ngo,'/');
  await ngo.locator('#food-search-input').fill('Food');
  await ngo.locator('#lang-select').selectOption('hi');
  await expect(ngo.locator('#food-search-input')).toHaveValue('Food');
  await ngo.locator('.qty-plus').first().click();
  await expect(ngo.locator('.qty-numeric-input').first()).toHaveValue('2');
  await ngo.locator('.partial-claim-form').first().locator('button[type=submit]').click();
  await ngo.waitForURL(/\/rescues\/\d+$/);
  const path=new URL(ngo.url()).pathname;
  times.push(await cycleLanguages(ngo));
  await visit(volunteer,'/volunteer/dashboard');
  await volunteer.locator('form[action$="/accept"]').first().locator('button').click();
  await volunteer.waitForURL('**'+path);
  times.push(await cycleLanguages(volunteer));
  await volunteer.locator('form[action$="/release"] [name=reason]').fill('Reassign');
  await volunteer.locator('#lang-select').selectOption('kn');
  await volunteer.locator('form[action$="/release"] button').click();
  await volunteer.locator('form[action$="/accept"] button').first().click();
  await volunteer.waitForURL('**'+path);
  const pickup=await volunteer.locator('code').textContent();
  await visit(donor,path);
  await donor.route('**/html5-qrcode.min.js',route=>route.fulfill({contentType:'application/javascript',
    body:'window.Html5Qrcode=class {async start(){} async stop(){}};'}));
  await donor.locator('#start-scanner').click();
  await expect(donor.locator('#stop-scanner')).toBeVisible();
  times.push(await cycleLanguages(donor));
  await donor.locator('#stop-scanner').click();
  await expect(donor.locator('#stop-scanner')).toBeHidden();
  for(const [page,code] of [[donor,pickup]] as const) {
    await page.locator('[name=token]').fill(code!);
    await page.locator('[name=temperature]').fill('60');
    await page.locator('[name=notes]').fill('Sealed');
    await page.locator('#lang-select').selectOption('hi');
    await page.locator('form[action$="/handover"] button:not([type=button])').click();
    await expect(page.locator('form[action$="/handover"]')).toHaveCount(0);
  }
  await visit(volunteer,path);
  const delivery=await volunteer.locator('code').textContent();
  await visit(ngo,path);
  await post(ngo,path+'/handover',{stage:'DELIVERY',token:delivery!,temperature:'60',notes:'Received'});
  await visit(ngo,path);
  await post(ngo,path+'/incidents',{details:'Packaging concern'});
  await visit(reviewer,'/admin/dashboard');
  const resolve=reviewer.locator('form[action$="/resolve"]').first();
  await resolve.locator('textarea').fill('Reviewed');
  await reviewer.locator('#lang-select').selectOption('kn');
  await resolve.locator('button').click();
  await expect(resolve).toHaveCount(0);
  const other=await post(ngo,'/claim/'+id,{quantity:'1',requestKey:randomUUID()});
  await visit(ngo,new URL(other,base).pathname);
  await ngo.locator('form[action$="/cancel"] [name=reason]').fill('Centre closed');
  await ngo.locator('#lang-select').selectOption('hi');
  await ngo.locator('form[action$="/cancel"] button').click();
  await expect(ngo.locator('form[action$="/cancel"]')).toHaveCount(0);
  await visit(donor,'/donations/manage');
  await donor.locator('#lang-select').selectOption('kn');
  await donor.locator('form[action$="/withdraw"] button').click();
  await donor.waitForURL('**/dashboard');
  // Error pages legitimately return a non-2xx HTTP status.
  const bad=await ngo.goto(base+'/not-a-page');
  expect(bad?.status()).toBe(404);times.push(await cycleLanguages(ngo));
  await ngo.goto(base+'/rescues/999999');
  times.push(await cycleLanguages(ngo));
  expect(errors.filter(msg=>!msg.includes('Failed to load resource: the server responded with a status of 404') &&
    !msg.includes('Failed to load resource: the server responded with a status of 400'))).toEqual([]);
  const worst=Math.max(...times);
  console.log('Slowest browser language update including layout: '+worst.toFixed(1)+' ms across '+times.length+' page visits');
  expect(worst).toBeLessThan(100);
  for(const page of [ngo,volunteer,reviewer,donor])await page.close();
});
