import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { useAuthAction } from '../auth/useAuthAction'
import { AuthFeedback } from '../components/AuthFeedback'
import { CredentialsForm } from '../components/CredentialsForm'
import { AppearanceSettings } from '../components/Appearance'
import { Modal } from '../components/Modal'
import { PinField } from '../components/PinField'
import { SecurityGuidelines } from '../components/SecurityGuidelines'
import { backupRequest, backupUpdated, type BackupFile, type RestoreSelection } from '../services/backups'
import { authRequest } from '../services/auth'

const date = (value: string) => Number.isNaN(new Date(value).getTime()) ? 'Fecha no disponible' : new Intl.DateTimeFormat('es-CO', { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value))
const kind = (value: BackupFile['kind']) => value === 'manual' ? 'Manual' : value === 'pre-restore' ? 'Antes de restaurar' : 'Antes de actualizar'

export function SecurityPage({ username, recoveryEmail, onCredentialsChanged, onBusyChange }: {
  username: string; recoveryEmail: string | null; onCredentialsChanged: () => void; onBusyChange: (busy: boolean) => void
}) {
  const [editing, setEditing] = useState(false)
  const [editingSeller, setEditingSeller] = useState(false)
  const [sellerName, setSellerName] = useState('')
  const [sellerPin, setSellerPin] = useState('')
  const [sellers, setSellers] = useState<{ username: string; active: boolean }[]>([])
  const [sellerError, setSellerError] = useState('')
  const [deletingSeller, setDeletingSeller] = useState<string | null>(null)
  const [disablingSeller, setDisablingSeller] = useState<string | null>(null)
  const [credentialsBusy, setCredentialsBusy] = useState(false)
  const [files, setFiles] = useState<BackupFile[]>([])
  const [loading, setLoading] = useState(false)
  const [loadError, setLoadError] = useState('')
  const [notice, setNotice] = useState('')
  const [working, setWorking] = useState('')
  const [showAll, setShowAll] = useState(false)
  const [selection, setSelection] = useState<RestoreSelection | null>(null)
  const [currentPin, setCurrentPin] = useState('')
  const action = useAuthAction()
  const restoreAction = useAuthAction()
  const desktop = Boolean(window.appbarpos)
  const busy = action.busy || restoreAction.busy || credentialsBusy

  useEffect(() => { onBusyChange(busy); return () => onBusyChange(false) }, [busy, onBusyChange])
  const reload = useCallback(async () => {
    if (!window.appbarpos) return
    setLoading(true); setLoadError('')
    try { setFiles(await backupRequest<BackupFile[]>('list')) }
    catch (failure) { setLoadError(failure instanceof Error ? failure.message : 'No se pudieron consultar los respaldos.') }
    finally { setLoading(false) }
  }, [])
  useEffect(() => { void reload() }, [reload])
  const reloadSellers = useCallback(async () => {
    try { setSellers(await authRequest<{ username: string; active: boolean }[]>('sellers')); setSellerError('') }
    catch (failure) { setSellerError(failure instanceof Error ? failure.message : 'No se pudieron consultar los vendedores.') }
  }, [])
  useEffect(() => { void reloadSellers() }, [reloadSellers])

  function operate(label: string, task: () => Promise<void>) {
    void action.run(async () => {
      setWorking(label); setNotice('')
      try { await task() } finally { setWorking('') }
    })
  }
  function restore(event: FormEvent) {
    event.preventDefault()
    if (!selection) return
    void restoreAction.run(async () => {
      setWorking('Restaurando datos. Espera mientras la aplicación vuelve a iniciar…'); setNotice('')
      try {
        await backupRequest('restore', { id: selection.id, currentPin })
        setNotice('Respaldo restaurado. Volviendo al inicio de sesión…')
      } finally { setCurrentPin(''); setWorking('') }
    })
  }
  function cancelRestore() {
    operate('Cerrando la revisión del respaldo…', async () => { await backupRequest('cancelRestore'); setSelection(null); setCurrentPin(''); restoreAction.setError('') })
  }

  return <div className="security-layout">
    <div className="security-options">
      <section aria-labelledby="access-options-title">
        <p className="eyebrow">ADMINISTRA TU ACCESO</p>
        <h2 id="access-options-title">Acceso del administrador</h2>
        <button id="edit-credentials" type="button" className="security-option" disabled={busy || loading} onClick={() => setEditing(true)}>
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.5" aria-hidden="true"><path d="M12 3 4 6v6c0 5 8 9 8 9s8-4 8-9V6Z" /><path d="m8 12 3 3 5-6" /></svg>
          <span><strong>Cambiar datos de acceso</strong><small>Usuario, PIN y correo de recuperación</small></span><span aria-hidden="true">›</span>
        </button>
        {!recoveryEmail && <p className="security-email-note">Añade un correo de recuperación en esta opción para poder restablecer tu PIN.</p>}
        <button type="button" className="security-option" disabled={busy} onClick={() => { setSellerName(''); setSellerPin(''); action.setError(''); setEditingSeller(true) }}><span><strong>Configurar acceso de vendedor</strong><small>Usuario y PIN para registrar ventas</small></span><span aria-hidden="true">›</span></button>
        <AppearanceSettings disabled={busy} />
        <h3>Vendedores</h3>
        {sellerError && <p className="form-error" role="alert">{sellerError}</p>}
        {sellers.length ? <div className="backup-list">{sellers.map(seller => <div className="backup-row" key={seller.username}><div><strong>{seller.username}</strong><small>{seller.active ? 'Activo' : 'Deshabilitado'}</small></div>{seller.active ? <button type="button" className="secondary-button" disabled={busy} onClick={() => { action.setError(''); setDisablingSeller(seller.username) }}>Deshabilitar</button> : <><button type="button" className="secondary-button" disabled={busy} onClick={() => { void action.run(async () => { await authRequest('seller-enable', { username: seller.username }); await reloadSellers() }) }}>Activar</button><button type="button" className="danger-button" disabled={busy} onClick={() => { action.setError(''); setDeletingSeller(seller.username) }}>Eliminar</button></>}</div>)}</div> : !sellerError && <p className="field-help">Todavía no hay vendedores configurados.</p>}
      </section>
      <section className="backup-panel" aria-labelledby="backups-title">
        <p className="eyebrow">PROTEGE LA INFORMACIÓN DE TU BAR</p>
        <h2 id="backups-title">Respaldos de datos</h2>
        <p className="form-description">Guarda productos, ventas, cuentas, datos de acceso e imágenes en un archivo ZIP. Conserva una copia fuera de este equipo.</p>
        <div className="backup-actions">
          <button id="create-backup" type="button" disabled={!desktop || busy || loading} onClick={() => operate('Creando respaldo…', async () => {
            await backupRequest<BackupFile>('create'); backupUpdated(); await reload(); setNotice('Respaldo creado y guardado en este equipo.')
          })}>Crear respaldo ahora</button>
          <button id="choose-backup" type="button" className="secondary-button" disabled={!desktop || busy || loading} onClick={() => operate('Comprobando el respaldo seleccionado…', async () => {
            const chosen = await backupRequest<RestoreSelection | null>('chooseRestore')
            if (chosen) { setSelection(chosen); setCurrentPin('') }
          })}>Restaurar desde un ZIP</button>
          <button id="open-backup-folder" type="button" className="text-button" disabled={!desktop || busy || loading} onClick={() => operate('Abriendo la carpeta…', async () => { await backupRequest('openFolder') })}>Abrir carpeta de respaldos</button>
        </div>
        {!desktop && <p className="field-help">Estas opciones están disponibles en la aplicación de escritorio.</p>}
        {working && <p className="backup-progress" role="status">{working}</p>}
        {notice && <p className="form-success" role="status">{notice}</p>}
        {!selection && <AuthFeedback error={action.error} remaining={action.remaining} />}
        <div className="backup-history-heading"><h3>Respaldos guardados</h3><button id="refresh-backups" type="button" className="text-button" disabled={!desktop || busy || loading} onClick={() => void reload()}>Actualizar lista</button></div>
        {loadError && <p className="form-error" role="alert">{loadError}</p>}
        {loading ? <p className="field-help" role="status">Consultando respaldos…</p> : files.length ? <>
          <div className="backup-list">{(showAll ? files : files.slice(0, 5)).map(file => <article className="backup-row" key={file.filename} data-backup-file={file.filename}>
            <div><strong>{date(file.createdAt)}</strong><small>{kind(file.kind)} · {(file.sizeBytes / 1024 / 1024).toLocaleString('es-CO', { maximumFractionDigits: 2 })} MB</small></div>
            <button type="button" className="secondary-button" disabled={busy} aria-label={`Guardar copia del respaldo del ${date(file.createdAt)}`} onClick={() => operate('Guardando una copia del respaldo…', async () => {
              const result = await backupRequest<{ saved: boolean } | null>('export', { filename: file.filename })
              if (result?.saved) setNotice('Copia guardada en la ubicación que elegiste.')
            })}>Guardar copia…</button>
          </article>)}</div>
          {files.length > 5 && <button type="button" className="text-button" disabled={busy} onClick={() => setShowAll(!showAll)}>{showAll ? 'Ver solo los últimos 5' : `Ver los ${files.length} respaldos`}</button>}
        </> : !loadError && desktop && <p className="field-help">No hay respaldos registrados. Crea el primero antes de continuar trabajando.</p>}
      </section>
    </div>
    <SecurityGuidelines />
    {editing && <Modal title="Cambiar datos de acceso" busy={credentialsBusy} onClose={() => setEditing(false)}>
      <CredentialsForm username={username} recoveryEmail={recoveryEmail} onChanged={onCredentialsChanged} onBusyChange={setCredentialsBusy} />
    </Modal>}
    {editingSeller && <Modal title="Acceso de vendedor" busy={action.busy} onClose={() => setEditingSeller(false)}>
      <p className="form-description">Crea un acceso para cada vendedor. Cada usuario podrá registrar ventas.</p>
      <form className="access-form" onSubmit={event => { event.preventDefault(); void action.run(async () => { await authRequest('seller', { username: sellerName, pin: sellerPin }); setSellerPin(''); setEditingSeller(false); await reloadSellers(); setNotice('Acceso de vendedor guardado.') }) }}>
        <label htmlFor="seller-username">Usuario</label><input id="seller-username" value={sellerName} onChange={event => setSellerName(event.target.value)} required maxLength={60} />
        <label htmlFor="seller-pin">PIN de 4 dígitos</label><PinField id="seller-pin" name="sellerPin" value={sellerPin} onChange={setSellerPin} autoComplete="new-password" disabled={action.busy} />
        <AuthFeedback error={action.error} remaining={action.remaining} />
        <footer className="dialog-actions"><button type="button" className="secondary-button" disabled={action.busy} onClick={() => setEditingSeller(false)}>Cancelar</button><button type="submit" disabled={action.busy}>Guardar acceso</button></footer>
      </form>
    </Modal>}
    {deletingSeller && <Modal title="Eliminar vendedor" busy={action.busy} onClose={() => setDeletingSeller(null)}>
      <p>Se eliminará el acceso de <strong>{deletingSeller}</strong> de forma permanente. Sus ventas y cuentas se conservarán.</p>
      {action.error && <p role="alert" className="form-error">{action.error}</p>}
      <footer className="dialog-actions"><button type="button" className="secondary-button" disabled={action.busy} onClick={() => setDeletingSeller(null)}>Cancelar</button>
        <button type="button" className="danger-button" disabled={action.busy} onClick={() => void action.run(async () => {
          await authRequest('seller-delete', { username: deletingSeller })
          setDeletingSeller(null); await reloadSellers(); setNotice('Vendedor eliminado.')
        })}>Eliminar vendedor</button></footer>
    </Modal>}
    {disablingSeller && <Modal title="Deshabilitar vendedor" busy={action.busy} onClose={() => setDisablingSeller(null)}>
      <p>¿Deshabilitar el acceso de <strong>{disablingSeller}</strong>?</p>
      <p className="form-description">No podrá iniciar sesión y su sesión abierta terminará. Las ventas y cuentas conservarán su nombre.</p>
      <AuthFeedback error={action.error} remaining={action.remaining} />
      <footer className="dialog-actions"><button type="button" className="secondary-button" disabled={action.busy} onClick={() => setDisablingSeller(null)}>Cancelar</button><button type="button" className="danger-button" disabled={action.busy} onClick={() => { void action.run(async () => { await authRequest('seller-disable', { username: disablingSeller }); setDisablingSeller(null); await reloadSellers() }) }}>Deshabilitar</button></footer>
    </Modal>}
    {selection && <Modal title="Restaurar respaldo" busy={busy} onClose={cancelRestore}>
      <div className="restore-summary"><strong>{date(selection.createdAt)}</strong><span>{selection.filename}</span></div>
      <p>Se recuperarán los datos y las imágenes de ese momento. Las ventas y los cambios posteriores no estarán incluidos.</p>
      <p className="restore-warning">Antes de reemplazar los datos se guardará una copia de seguridad del estado actual. Al terminar, tendrás que iniciar sesión con el usuario y el PIN que existían en ese respaldo.</p>
      <form className="access-form" onSubmit={restore}>
        <label htmlFor="restore-current-pin">Confirma tu PIN actual</label>
        <PinField id="restore-current-pin" name="currentPin" value={currentPin} onChange={setCurrentPin} autoComplete="current-password" disabled={busy} />
        <AuthFeedback error={restoreAction.error} remaining={restoreAction.remaining} />
        <AuthFeedback error={action.error} remaining={action.remaining} />
        {working && <p role="status">{working}</p>}
        <footer className="dialog-actions"><button type="button" className="secondary-button" disabled={busy} onClick={cancelRestore}>Cancelar</button><button id="confirm-restore" type="submit" className="danger-button" disabled={busy || restoreAction.remaining > 0}>Restaurar y reiniciar</button></footer>
      </form>
    </Modal>}
  </div>
}
