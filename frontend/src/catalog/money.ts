export function formatCopInput(value: string): string {
  const raw = value.replaceAll('.', '')
  if (!/^\d{0,13}(,\d{0,2})?$/.test(raw)) return value
  const [pesos, cents] = raw.split(',')
  const grouped = pesos.replace(/\B(?=(\d{3})+(?!\d))/g, '.')
  return cents === undefined ? grouped : grouped + ',' + cents
}

export function copInputMinor(value: string): number | null {
  const match = value.match(/^(\d{1,13}|\d{1,3}(?:\.\d{3}){1,4})(?:,(\d{1,2}))?$/)
  if (!match) return null
  const pesos = match[1].replaceAll('.', '')
  if (pesos.length > 13) return null
  const minor = Number(pesos + (match[2] ?? '').padEnd(2, '0'))
  return minor > 0 && Number.isSafeInteger(minor) ? minor : null
}

// Conservar centavos exactos incluso al editar importes próximos al límite seguro de JSON.
export function priceInput(minor: number): string {
  const value = BigInt(minor)
  return `${value / 100n}.${(value % 100n).toString().padStart(2, '0')}`
}

export function money(minor: number): string {
  const value = BigInt(minor)
  const parts = new Intl.NumberFormat('es-CO', { style: 'currency', currency: 'COP', maximumFractionDigits: 0 }).formatToParts(value / 100n)
  const lastInteger = parts.map((part) => part.type).lastIndexOf('integer')
  const cents = value % 100n
  const fraction = cents === 0n ? '' : ',' + cents.toString().padStart(2, '0').replace(/0$/, '')
  return parts.map((part, index) => part.value + (index === lastInteger ? fraction : '')).join('')
}
