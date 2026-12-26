import { useId, useLayoutEffect, useRef, useState } from 'react'
import './LogEntryDialog.css'

export default function LogEntryDialog({
  className, mode, title, description, editor, mutate, onDismiss, onSuccess,
  submitLabel, submittingLabel, children,
}) {
  const dialogRef = useRef(null)
  const activeRequest = useRef(null)
  const closingRef = useRef(false)
  const headingId = useId()
  const descriptionId = useId()
  const [draft, setDraft] = useState(editor?.initialDraft)
  const [errors, setErrors] = useState({})
  const [requestError, setRequestError] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const deleting = mode === 'delete'

  useLayoutEffect(() => {
    const dialog = dialogRef.current
    closingRef.current = false
    dialog.showModal()
    return () => {
      activeRequest.current?.abort()
      closingRef.current = true
      if (dialog.open) dialog.close()
    }
  }, [])

  function dismiss() {
    if (activeRequest.current) return
    closingRef.current = true
    if (dialogRef.current?.open) dialogRef.current.close()
    onDismiss()
  }

  function handleCancel(event) {
    event.preventDefault()
    dismiss()
  }

  function handleDialogClose() {
    // Ignore queued close events from an earlier StrictMode cleanup while the dialog is open again.
    if (closingRef.current || dialogRef.current?.open) return
    closingRef.current = true
    onDismiss()
  }

  function handleChange({ target: { name, value } }) {
    setDraft(previous => ({ ...previous, [name]: value }))
    setErrors(previous => ({ ...previous, [name]: undefined }))
    setRequestError('')
  }

  async function handleSubmit(event) {
    event.preventDefault()
    if (activeRequest.current) return

    let payload
    if (!deleting) {
      const validation = editor.validate(draft)
      setErrors(validation.errors)
      if (!validation.payload) {
        setRequestError('')
        event.currentTarget.elements.namedItem(Object.keys(validation.errors)[0])?.focus()
        return
      }
      payload = validation.payload
    }

    const controller = new AbortController()
    activeRequest.current = controller
    setSubmitting(true)
    setRequestError('')
    try {
      await mutate(payload, { signal: controller.signal })
      if (controller.signal.aborted) return
      closingRef.current = true
      if (dialogRef.current?.open) dialogRef.current.close()
      onSuccess()
    } catch (error) {
      if (!controller.signal.aborted && error.name !== 'AbortError') {
        setRequestError(error instanceof TypeError ? 'Could not reach the server. Please try again.' : error.message)
      }
    } finally {
      activeRequest.current = null
      if (!controller.signal.aborted) setSubmitting(false)
    }
  }

  return (
    <dialog ref={dialogRef} className={`log-entry-dialog ${className}`} aria-labelledby={headingId}
      aria-describedby={description ? descriptionId : undefined} onCancel={handleCancel} onClose={handleDialogClose}>
      <h2 id={headingId}>{title}</h2>
      {description && <p id={descriptionId} className="log-dialog-description">{description}</p>}
      <form onSubmit={handleSubmit} noValidate aria-busy={submitting}>
        {deleting ? children : (
          <fieldset className="log-edit-fields" disabled={submitting}>
            <legend className="auth-sr-only">{editor.legend}</legend>
            {editor.fields.map(({ name, label, type, min, max, step, inputMode }) => {
              const inputId = headingId + '-' + name
              const errorId = inputId + '-error'
              return (
                <div className="log-edit-field" key={name}>
                  <label htmlFor={inputId}>{label}</label>
                  <input id={inputId} name={name} type={type} value={draft[name]} onChange={handleChange} required
                    min={min} max={max} step={step ?? (type === 'number' ? 'any' : undefined)}
                    inputMode={inputMode ?? (type === 'number' ? 'decimal' : undefined)}
                    aria-invalid={Boolean(errors[name])} aria-describedby={errors[name] ? errorId : undefined} />
                  {errors[name] && <p id={errorId} className="log-field-error" role="alert">{errors[name]}</p>}
                </div>
              )
            })}
          </fieldset>
        )}
        {requestError && <p className="error-message" role="alert">{requestError}</p>}
        {submitting && <p className="auth-sr-only" role="status">{deleting ? 'Deleting entry…' : 'Saving entry…'}</p>}
        <div className="log-entry-actions">
          <button type="button" className="log-action" onClick={dismiss} disabled={submitting}>Cancel</button>
          <button type="submit" className={deleting ? 'log-action log-action--danger' : 'log-action log-action--save'}
            disabled={submitting}>
            {deleting
              ? (submitting ? (submittingLabel ?? 'Deleting…') : (submitLabel ?? 'Confirm Delete'))
              : (submitting ? (submittingLabel ?? 'Saving…') : (submitLabel ?? 'Save'))}
          </button>
        </div>
      </form>
    </dialog>
  )
}
