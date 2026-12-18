import { createContext, useContext, useEffect, useState, type ReactNode } from 'react'
import { catalogRequest } from '../services/catalog'
import { Modal } from './Modal'

type Appearance = { name: string; logo: string | null; primary: string; sidebar: string }
const defaults: Appearance = { name: 'AppBarPOS', logo: null, primary: '#c45a1c', sidebar: '#1d1d1c' }
const Theme = createContext({ value: defaults, update: (_value: Appearance) => {} })

function ink(hex: string) {
  const [r, g, b] = [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255)
    .map(c => c <= .04045 ? c / 12.92 : ((c + .055) / 1.055) ** 2.4)
  return .2126 * r + .7152 * g + .0722 * b > .179 ? '#101010' : '#ffffff'
}

export function AppearanceProvider({ children }: { children: ReactNode }) {
  const [value, update] = useState(defaults)
  useEffect(() => {
    let current = true
    catalogRequest<Appearance>('appearance').then(data => { if (current) update(data) }).catch(() => {})
    return () => { current = false }
  }, [])
  useEffect(() => {
    document.title = value.name
    const style = document.documentElement.style
    style.setProperty('--color-accent', value.primary)
    style.setProperty('--color-on-accent', ink(value.primary))
    style.setProperty('--color-sidebar', value.sidebar)
    style.setProperty('--sidebar-ink', ink(value.sidebar))
  }, [value])
  return <Theme.Provider value={{ value, update }}>{children}</Theme.Provider>
}

export function useAppName() {
  return useContext(Theme).value.name
}

export function useExportName() {
  return useAppName().replace(/[<>:"/\\|?*]/g, '-')
}

export function Logo({ receipt = false }: { receipt?: boolean }) {
  const { logo } = useContext(Theme).value
  if (!logo) return receipt ? null : <span className="brand-icon">A</span>
  return <img className={receipt ? 'receipt-logo' : 'brand-logo'} src={logo} alt="" />
}

async function loadLogo(file: File) {
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type) || file.size > 5 * 1024 * 1024)
    throw new Error('Selecciona una imagen PNG, JPG o WebP de máximo 5 MB.')
  const image = await createImageBitmap(file)
  try {
    const scale = Math.min(1, 256 / Math.max(image.width, image.height))
    const canvas = document.createElement('canvas')
    canvas.width = Math.max(1, Math.round(image.width * scale))
    canvas.height = Math.max(1, Math.round(image.height * scale))
    canvas.getContext('2d')!.drawImage(image, 0, 0, canvas.width, canvas.height)
    return canvas.toDataURL('image/png')
  } finally { image.close() }
}

export function AppearanceSettings({ disabled }: { disabled: boolean }) {
  const { value, update } = useContext(Theme)
  const [draft, setDraft] = useState<Appearance | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  async function save() {
    if (!draft || busy) return
    setBusy(true); setError('')
    try {
      update(await catalogRequest<Appearance>('saveAppearance', draft))
      setDraft(null)
    } catch (e) { setError(e instanceof Error ? e.message : 'No se pudo guardar la apariencia.') }
    finally { setBusy(false) }
  }
  return <>
    <button type="button" className="security-option" disabled={disabled} onClick={() => { setDraft(value); setError('') }}>
      <span><strong>Nombre, logo y colores</strong><small>Personaliza la aplicación y los comprobantes</small></span><span aria-hidden="true">›</span>
    </button>
    {draft && <Modal title="Nombre, logo y colores" busy={busy} onClose={() => setDraft(null)}>
      <fieldset className="appearance-options" disabled={busy}>
        <div className="brand" style={{ background: draft.sidebar, color: ink(draft.sidebar) }}>
          {draft.logo ? <img className="brand-logo" src={draft.logo} alt="" /> : <span className="brand-icon">A</span>}
          {draft.name.trim() || defaults.name} <span style={{ background: draft.primary, color: ink(draft.primary) }}>Ventas</span>
        </div>
        <label>Nombre de la aplicación
          <input type="text" id="app-name" placeholder="AppBarPOS" maxLength={60} required
            value={draft.name} onChange={event => setDraft({ ...draft, name: event.target.value })} />
        </label>
        <label>Logo · PNG, JPG o WebP de hasta 5 MB
          <input type="file" accept="image/png,image/jpeg,image/webp" onChange={async event => {
            const file = event.target.files?.[0]
            if (!file) return
            event.target.value = ''
            setBusy(true); setError('')
            try { setDraft({ ...draft, logo: await loadLogo(file) }) }
            catch { setError('Usa una imagen válida PNG, JPG o WebP de hasta 5 MB.') }
            finally { setBusy(false) }
          }} />
        </label>
        {draft.logo && <button className="text-button" onClick={() => setDraft({ ...draft, logo: null })}>Quitar logo</button>}
        <label>Color principal<input type="color" value={draft.primary} onChange={e => setDraft({ ...draft, primary: e.target.value })} /></label>
        <label>Barra lateral<input type="color" value={draft.sidebar} onChange={e => setDraft({ ...draft, sidebar: e.target.value })} /></label>
        <button className="text-button" onClick={() => setDraft(defaults)}>Restablecer apariencia original</button>
      </fieldset>
      {error && <p role="alert" className="form-error">{error}</p>}
      <footer className="dialog-actions"><button className="secondary-button" disabled={busy} onClick={() => setDraft(null)}>Cancelar</button>
        <button className="primary-button" disabled={busy || !draft.name.trim()} onClick={() => void save()}>Guardar cambios</button></footer>
    </Modal>}
  </>
}
