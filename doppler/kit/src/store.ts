import type { Bag } from '../../core/bag.js';

const KEY = 'livebags.doppler.bags.v1';

export function loadBags(): Bag[] {
  try { return JSON.parse(localStorage.getItem(KEY) ?? '[]'); } catch { return []; }
}
export function saveBags(bags: Bag[]) { localStorage.setItem(KEY, JSON.stringify(bags)); window.dispatchEvent(new Event('livebags:bags')); }
export function upsertBag(b: Bag) { const all = loadBags().filter((x) => x.id !== b.id); saveBags([b, ...all]); }
export function removeBag(id: string) { saveBags(loadBags().filter((x) => x.id !== id)); }
export function newBagId() { return Math.random().toString(36).slice(2, 10); }
