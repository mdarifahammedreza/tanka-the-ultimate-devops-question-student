import { test } from 'node:test';
import assert from 'node:assert/strict';
import { formatMinor, parseMajor, MAX_MINOR } from '../src/money.js';

test('formatMinor renders minor units without float drift', () => {
  assert.equal(formatMinor(100000, 'USD'), '$1,000.00');
  assert.equal(formatMinor(5, 'BDT'), '৳0.05');
  assert.equal(formatMinor(-2500, 'USD'), '-$25.00');
});

test('parseMajor accepts at most two decimals and positive amounts', () => {
  assert.equal(parseMajor('12.5'), 1250);
  assert.equal(parseMajor('0.01'), 1);
  assert.equal(parseMajor('10'), 1000);
  for (const bad of ['', '0', '-1', '1.234', 'abc', '1e3', '0.00']) assert.equal(parseMajor(bad), null, bad);
});

test('parseMajor enforces the platform maximum', () => {
  assert.equal(parseMajor(String(MAX_MINOR / 100)), MAX_MINOR);
  assert.equal(parseMajor(String(MAX_MINOR / 100 + 1)), null);
});
