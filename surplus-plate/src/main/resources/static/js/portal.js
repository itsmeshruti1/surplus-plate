const savedTheme = localStorage.getItem('surplus_plate_theme');
if (savedTheme === 'dark') document.documentElement.setAttribute('data-theme', 'dark');
const roleSelector = document.querySelector('select[name=role]');
const credential = document.querySelector('input[name=credential]');
if (roleSelector instanceof HTMLSelectElement && credential instanceof HTMLInputElement) {
  const update = () => { credential.required = roleSelector.value !== 'VOLUNTEER'; };
  update();
  roleSelector.addEventListener('change', update);
}
for (const input of document.querySelectorAll('input[type=password]')) {
  if (!(input instanceof HTMLInputElement)) continue;
  const label = input.closest('label');
  const toggle = document.createElement('button');
  toggle.type = 'button';
  toggle.className = 'btn btn-secondary btn-sm';
  window.SurplusI18n.text(toggle, 'Show password');
  toggle.setAttribute('aria-pressed', 'false');
  label.after(toggle);
  toggle.addEventListener('click', () => {
    const show = input.type === 'password';
    input.type = show ? 'text' : 'password';
    window.SurplusI18n.text(toggle, show ? 'Hide password' : 'Show password');
    toggle.setAttribute('aria-pressed', String(show));
  });
  if (input.autocomplete !== 'new-password') continue;
  const feedback = document.createElement('small');
  feedback.setAttribute('aria-live', 'polite');
  label.append(feedback);
  const validate = () => {
    const password = input.form.elements.namedItem('password');
    if (!(password instanceof HTMLInputElement)) return;
    let message = '';
    if (input.value && input.name === 'confirmation' && input.value !== password.value)
      message = 'Passwords must match.';
    else if (input.value && (input.value.length < 12 || new TextEncoder().encode(input.value).length > 72))
      message = 'Use at least 12 characters and at most 72 UTF-8 bytes.';
    input.setCustomValidity(window.SurplusI18n.t(message));
    window.SurplusI18n.text(feedback,message);
  };
  input.form.addEventListener('input',validate);
  document.addEventListener('surplus:language',validate);
}

for (const form of document.querySelectorAll('.review-form')) {
  if (!(form instanceof HTMLFormElement)) continue;
  form.addEventListener('submit', async event => {
    event.preventDefault();
    if (form.getAttribute('aria-busy') === 'true') return;
    const data = new FormData(form, event.submitter);
    form.setAttribute('aria-busy', 'true');
    const buttons = form.querySelectorAll('button');
    buttons.forEach(button => button.disabled = true);
    const original = event.submitter.getAttribute('value') === 'VERIFIED' ? 'Approve' : 'Reject';
    window.SurplusI18n.text(event.submitter,'Saving...');
    const error = document.getElementById('review-error');
    error.hidden = true;
    try {
      const response = await fetch(form.action, {method: 'POST', body: data, headers: {'Accept':'application/json'}});
      if (!response.ok || response.redirected) throw new Error();
      await response.json();
      location.reload();
    } catch {
      window.SurplusI18n.text(error,'The decision could not be confirmed. Refresh to check the current status and try again.');
      error.hidden = false;
      form.removeAttribute('aria-busy');
      buttons.forEach(button => button.disabled = false);
      window.SurplusI18n.text(event.submitter,original);
    }
  });
}
