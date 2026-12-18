import { test } from 'node:test'
import { strict as assert } from 'node:assert'
import { money, priceInput, formatCopInput, copInputMinor } from './money.ts'

test('editar un precio conserva todos sus centavos y ceros', () => {
  assert.equal(priceInput(650050), '6500.50')
  assert.equal(priceInput(0), '0.00')
  assert.equal(priceInput(1), '0.01')
  assert.equal(priceInput(Number.MAX_SAFE_INTEGER), '90071992547409.91')
})

test('la presentación COP no redondea los centavos de importes grandes', () => {
  assert.ok(money(650050).includes('6.500,5'))
  assert.ok(money(1).includes('0,01'))
  assert.ok(money(Number.MAX_SAFE_INTEGER).includes('90.071.992.547.409,91'))
})

test('el precio de la michelada separa miles al escribir y al borrar', () => {
  let input = ''
  for (const [index, expected] of ['', '1', '12', '120', '1.200', '12.000', '120.000', '1.200.000'].entries()) {
    if (index) input = formatCopInput(input + '1200000'[index - 1])
    assert.equal(input, expected)
    if (index) assert.equal(copInputMinor(input), Number('1200000'.slice(0, index)) * 100)
  }
  assert.equal(formatCopInput(input.slice(0, -1)), '120.000')
  assert.equal(formatCopInput('12000,50'), '12.000,50')
  assert.equal(copInputMinor('12.000,50'), 1200050)
  for (const invalid of ['', '0', '1.000,', '1.000,123', '10000000000000']) assert.equal(copInputMinor(invalid), null)
})
