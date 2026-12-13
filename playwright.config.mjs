import {defineConfig} from '@playwright/test';
import {existsSync} from 'node:fs';
const chrome = process.env.CHROME_PATH || (process.platform === 'win32' && 'C:/Program Files/Google/Chrome/Application/chrome.exe');
export default defineConfig({
  testDir: './tests', workers: 1, timeout: 120000,
  use: { launchOptions: {executablePath: chrome && existsSync(chrome) ? chrome : undefined} }
});
