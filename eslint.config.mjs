import globals from 'globals';
export default [{
  files: ['**/*.js', '**/*.mjs'],
  languageOptions: { globals: { ...globals.browser, ...globals.node, Html5Qrcode: 'readonly' } },
  rules: { 'no-undef': 'error', 'no-unused-vars': ['error', {caughtErrors:'none'}], 'no-debugger': 'error', 'no-console': 'error' }
}];
