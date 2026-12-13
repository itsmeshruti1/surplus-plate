/* All three catalogs arrive with the page. Bind only the presentation of each control. */
(() => {
  // Decode the bundled script subsets in the background while the initial page is interactive.
  document.fonts?.load('14px "Surplus Regional"','ಕह').catch(() => {});
  const version = window.surplusCatalogVersion;
  const cacheKey = 'surplus.translations';
  let catalog = window.surplusCatalog;
  if (!catalog) {
    try { catalog = JSON.parse(localStorage.getItem(cacheKey) || '{}'); } catch { catalog = {}; }
  }
  if (!catalog || typeof catalog !== 'object') catalog = {};
  const supported = ['en', 'kn', 'hi'];
  let saved;
  try { saved = localStorage.getItem('surplus.language'); } catch { /* Storage can be disabled. */ }
  const requested = new URLSearchParams(location.search).get('lang');
  let locale = [requested, saved, document.documentElement.lang].find(value => supported.includes(value)) || 'en';
  const bindings = new Map();
  const dates = new Map();
  const numbers = new Map();
  for (const language of supported) {
    numbers.set(language, new Intl.NumberFormat(language + '-IN'));
    dates.set(language, new Intl.DateTimeFormat(language + '-IN', {dateStyle:'medium', timeStyle:'short', timeZone:'Asia/Kolkata'}));
  }

  function t(key, args = []) {
    const current = catalog[locale] || {};
    const english = catalog.en || {};
    const value = Object.hasOwn(current,key) ? current[key] : Object.hasOwn(english,key) ? english[key] : key;
    return String(value).replace(/\{(\d+)\}/g, (match, i) => args[i] ?? match);
  }
  function bind(node, slot, render) {
    let slots = bindings.get(node);
    if (!slots) { slots = new Map(); bindings.set(node, slots); }
    slots.set(slot, render);
    render();
  }
  /** @param {Node} element @param {string} key @param {unknown[] | (()=>unknown[])} args */
  function text(element, key, args = []) {
    bind(element, 'text', () => {
      const value = t(key, typeof args === 'function' ? args() : args);
      if (element.textContent !== value) element.textContent = value;
    });
  }
  function release(element) {
    bindings.delete(element);
    element.querySelectorAll('*').forEach(node => bindings.delete(node));
  }
  function attr(element, name, key) {
    bind(element, name, () => { const value=t(key); if(element.getAttribute(name)!==value) element.setAttribute(name,value); });
  }
  function number(element, value) {
    bind(element, 'text', () => { element.textContent = numbers.get(locale).format(value); });
  }
  function date(element, source) {
    const value = new Date(source);
    if (Number.isFinite(value.getTime())) bind(element, 'text', () => { element.textContent = dates.get(locale).format(value); });
  }

  // Stored events contain participant-supplied names, notes and reasons. Substitute those verbatim.
  /** @type {[RegExp,string,string?][]} */
  const patterns = [
    [/^New food available: ([\s\S]*)$/, 'New food available: {0}'],
    [/^Your account review result: (\w+)$/, 'Your account review result: {0}', 'k'],
    [/^Reservation #(\d+) created\.$/, 'event.RESERVED'],
    [/^Rescue #(\d+) has a volunteer\.$/, 'event.ACCEPTED'],
    [/^Rescue #(\d+): pickup confirmed$/, 'event.PICKUP'],
    [/^Rescue #(\d+): delivery confirmed$/, 'event.DELIVERY'],
    [/^Rescue #(\d+) expires within an hour\.$/, 'event.DEADLINE_ALERT'],
    [/^Rescue #(\d+) missed its deadline\. Do not distribute expired food\.$/, 'Rescue #{0} missed its deadline. Do not distribute expired food.'],
    [/^Rescue #(\d+) cancelled: ([\s\S]*)$/, 'Rescue #{0} cancelled: {1}'],
    [/^Rescue #(\d+) needs a replacement volunteer: ([\s\S]*)$/, 'Rescue #{0} needs a replacement volunteer: {1}'],
    [/^Incident #(\d+) resolved: ([\s\S]*)$/, 'Incident #{0} resolved: {1}'],
    [/^Incident #(\d+) requires review\.$/, 'Incident #{0} requires review.'],
    [/^Safety incident reported for rescue #(\d+)\. Review before further handling\.$/, 'Safety incident reported for rescue #{0}. Review before further handling.'],
    [/^(\d+) portions reserved for ([\s\S]*)$/, '{0} portions reserved for {1}', 'n'],
    [/^Handover recorded at ([-\d.]+) C$/, 'Handover recorded at {0} C', 'n'],
    [/^Expires in (\d+) h (\d+) min$/, 'Expires in {0} h {1} min', 'nn'],
    [/^(.+) is required \(maximum (\d+) characters\)\.$/, '{0} is required (maximum {1} characters).', 'kn'],
    [/^Enter a valid (.+)\.$/, 'Enter a valid {0}.', 'k'],
    [/^This action requires the (\w+) role\.$/, 'This action requires the {0} role.', 'k']
  ];
  function system(element, source) {
    if (!Object.hasOwn(catalog.en || {},source)) {
      for (const [regex,key,kinds] of patterns) {
        const match = /** @type {RegExp} */ (regex).exec(source);
        if (match) { text(element,key,() => formatArgs(match.slice(1),kinds)); return; }
      }
    }
    text(element,source);
  }
  function formatArgs(args,kinds = '') {
    return args.map((value,i) => kinds[i] === 'n' ? numbers.get(locale).format(Number(value)) : kinds[i] === 'k' ? t(value) : value);
  }

  function indexPage() {
    document.querySelectorAll('[data-i18n], [data-message], [data-date], [data-number], [data-system]').forEach(element => {
      const el = /** @type {HTMLElement} */ (element);
      const d = el.dataset;
      if (d.message !== undefined) {
        const args = [d.arg0,d.arg1,d.arg2].filter(x => x !== undefined);
        if (!args.length && !Object.hasOwn(catalog.en || {},d.message) && d.message.includes('.')) return;
        text(el,d.message,() => formatArgs(args,d.kinds));
      } else if (d.date !== undefined) date(el,d.date);
      else if (d.number !== undefined) number(el,Number(d.number));
      else if (d.system !== undefined) system(el,el.textContent.trim());
      else for (const node of el.childNodes) {
        if (node.nodeType !== Node.TEXT_NODE) continue;
        const original = node.nodeValue;
        const key = original.trim().replace(/\s+/g,' ');
        if (!key) continue;
        const prefix = original.match(/^\s*/)[0], suffix = original.match(/\s*$/)[0];
        bind(node,'text',() => {const value=prefix+t(key)+suffix; if(node.nodeValue!==value) node.nodeValue=value;});
      }
    });
    document.querySelectorAll('[placeholder],[aria-label],[title],[alt]').forEach(el => {
      for (const name of ['placeholder','aria-label','title','alt']) {
        if (el.hasAttribute(name)) attr(el,name,el.getAttribute('data-'+name+'-key') || el.getAttribute(name));
      }
    });
  }
  let cookieTimer;
  function persist() {
    try { localStorage.setItem('surplus.language',locale); } catch { /* Cookie is also supported. */ }
    // The server reads this same preference on the next normal request.
    clearTimeout(cookieTimer);
    cookieTimer = setTimeout(() => {
      document.cookie = 'SURPLUS_PLATE_LOCALE=' + locale + '; Path=/; Max-Age=31536000; SameSite=Lax';
    },0);
  }
  const pickers = document.querySelectorAll('[data-language-picker]');
  function documentLanguage() {
    document.documentElement.lang = locale;
    document.documentElement.dir = /^(ar|fa|he|ur)(-|$)/.test(locale) ? 'rtl' : 'ltr';
    pickers.forEach(element => { /** @type {HTMLSelectElement} */ (element).value = locale; });
  }
  function select(next) {
    if (!supported.includes(next) || next === locale) return;
    locale = next;
    documentLanguage();
    for (const [node,slots] of bindings) {
      if (node.isConnected) slots.forEach(render => render());
      else bindings.delete(node);
    }
    document.dispatchEvent(new Event('surplus:language'));
    persist();
  }
  window.SurplusI18n = {t,text,attr,number,system,release,select, formatNumber:value => numbers.get(locale).format(value), get locale(){return locale;}};
  // Native validation bubbles follow the OS language and cannot be retranslated while visible.
  const validation = new Map();
  let invalidId = 0;
  function showValidation(input) {
    const state = input.validity;
    let output = validation.get(input);
    if (state.valid) {
      if (output) output.hidden = true;
      return;
    }
    if (!output) {
      output = document.createElement('small');
      output.id = 'validation-' + ++invalidId;
      output.setAttribute('role','alert');
      (input.closest('label') || input).after(output);
      input.setAttribute('aria-describedby', [input.getAttribute('aria-describedby'),output.id].filter(Boolean).join(' '));
      validation.set(input,output);
    }
    output.hidden = false;
    if (state.customError) output.textContent = input.validationMessage;
    else if (state.valueMissing) text(output,'Please complete this field.');
    else if (state.typeMismatch && input.type === 'email') text(output,'Enter a valid email address.');
    else if (state.tooShort) text(output,'Use at least {0} characters.',() => [numbers.get(locale).format(input.minLength)]);
    else if ((state.rangeUnderflow || state.rangeOverflow) && input.min && input.max) text(output,'Enter a value between {0} and {1}.',() => [numbers.get(locale).format(input.min),numbers.get(locale).format(input.max)]);
    else text(output,'Enter a value in the indicated format.');
  }
  document.addEventListener('invalid', event => {
    const input = event.target;
    if (!(input instanceof HTMLInputElement || input instanceof HTMLSelectElement || input instanceof HTMLTextAreaElement)) return;
    event.preventDefault();showValidation(input);
    if(input.form?.querySelector(':invalid') === input) input.focus();
  },true);
  document.addEventListener('input', event => {
    if(validation.has(event.target)) showValidation(event.target);
  });
  document.addEventListener('surplus:language', () => queueMicrotask(() => {
    validation.forEach((output,input) => { if (!output.hidden) showValidation(input); });
  }));
  indexPage();
  documentLanguage();
  if(requested === locale) {
    persist();
    const url = new URL(location.href);
    url.searchParams.delete('lang');
    history.replaceState(history.state,'',url);
  }
  pickers.forEach(el => el.addEventListener('change', () => select(/** @type {HTMLSelectElement} */ (el).value)));
  setTimeout(() => {
    try {
      if (version && localStorage.getItem(cacheKey+'.version') !== version) {
        localStorage.setItem(cacheKey,JSON.stringify(catalog));localStorage.setItem(cacheKey+'.version',version);
      }
    } catch { /* The in-memory catalog is sufficient when storage is full. */ }
  },0);
})();
