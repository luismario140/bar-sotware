import { test } from 'node:test'
import { strict as assert } from 'node:assert'
import { isFixedCategory, isMicheladaBeverageCategory } from './categories.ts'

test('solo permite cervezas y bebidas sin alcohol como bebidas para micheladas', () => {
  assert.equal(isMicheladaBeverageCategory('Cervezas'), true)
  assert.equal(isMicheladaBeverageCategory(' bebidas sin alcohol - energizantes '), true)
  assert.equal(isMicheladaBeverageCategory('Aguardientes'), false)
  assert.equal(isMicheladaBeverageCategory('Bebidas preparadas mezclas'), false)
})

test('solo las tres categorías iniciales son fijas', () => {
  for (const name of ['Micheladas', ' cervezas ', 'Bebidas sin alcohol - energizantes']) assert.equal(isFixedCategory(name), true)
  for (const name of ['Rones', 'Bebidas de la casa', 'Cócteles']) assert.equal(isFixedCategory(name), false)
})
