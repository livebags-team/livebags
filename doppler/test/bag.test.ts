import { test } from 'node:test';
import assert from 'node:assert/strict';
import { pnlPct, stepIndex, crossedStep, targetBarPosition, targetHit, toUnits, fromUnits, applySlippage, closeWords, type Bag } from '../core/bag.js';

const bag = (o: Partial<Bag> = {}): Bag => ({ id: 'b', chain: 'base', token: '0x0000000000000000000000000000000000000001', symbol: 'TEST', mode: 'paper', amount: '1000000000000000000', decimals: 18, entryPrice: 1, stepPct: 10, openedAt: 0, ...o });

test('pnl', () => {
  assert.equal(pnlPct(1, 1.25), 25);
  assert.equal(pnlPct(2, 1), -50);
  assert.equal(pnlPct(0, 5), 0);
});

test('steps', () => {
  assert.equal(stepIndex(23, 10), 2);
  assert.equal(stepIndex(-12, 10), -1);
  assert.equal(stepIndex(9.9, 10), 0);
  assert.equal(crossedStep(bag({ lastStep: 1 }), 21), 2);
  assert.equal(crossedStep(bag({ lastStep: 2 }), 25), null);
});

test('target bar', () => {
  const b = { entryPrice: 1, takeProfit: 2, stopLoss: 0.5 };
  assert.equal(targetBarPosition(b, 1), 0.5);
  assert.equal(targetBarPosition(b, 2), 1);
  assert.equal(targetBarPosition(b, 0.5), 0);
  assert.equal(targetBarPosition(b, 1.5), 0.75);
  assert.equal(targetHit(b, 2.1), 'take-profit');
  assert.equal(targetHit(b, 0.4), 'stop-loss');
  assert.equal(targetHit(b, 1), null);
});

test('units', () => {
  assert.equal(toUnits('1500000000000000000', 18), 1.5);
  assert.equal(toUnits('5', 6), 0.000005);
  assert.equal(fromUnits(1.5, 18), '1500000000000000000');
  assert.equal(fromUnits(0, 18), '0');
});

test('slippage', () => {
  assert.equal(applySlippage(10_000n, 300), 9_700n);
  assert.equal(applySlippage(10_000n, 0), 10_000n);
});

test('close words', () => {
  assert.equal(closeWords('DOP', 5).title, 'Bag secured');
  assert.equal(closeWords('DOP', -5).title, 'Bag closed');
});
