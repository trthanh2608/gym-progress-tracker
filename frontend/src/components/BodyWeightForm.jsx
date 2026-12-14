import { useEffect, useMemo, useRef, useState } from 'react'
import { createBodyWeightLog } from '../services/api'
import { validateBodyWeightDraft } from '../utils/bodyWeightEdit'
import { parseCalendarDay } from '../utils/calendarDate'
import { formatLocalCalendarDate, resolveLogDate } from '../utils/dashboardMetrics'
import './BodyWeightForm.css'

function BodyWeightForm({ onWeightAdded, existingRecords = [] }) {
  const [weight, setWeight] = useState('')
  const [logDate, setLogDate] = useState(() => formatLocalCalendarDate())
  const [fieldErrors, setFieldErrors] = useState({})
  const [submitting, setSubmitting] = useState(false)
  const [successMessage, setSuccessMessage] = useState(null)
  const [error, setError] = useState(null)
  const activeRequest = useRef(null)
  const mounted = useRef(true)

  const existingCountForDate = useMemo(() => {
    if (parseCalendarDay(logDate) === null || !Array.isArray(existingRecords)) {
      return 0
    }
    let count = 0
    for (const record of existingRecords) {
      if (resolveLogDate(record) === logDate) {
        count += 1
      }
    }
    return count
  }, [existingRecords, logDate])

  const dateDescribedBy = [
    fieldErrors.logDate ? 'measurement-date-error' : null,
    existingCountForDate > 0 ? 'measurement-date-hint' : null,
  ].filter(Boolean).join(' ') || undefined

  useEffect(() => {
    mounted.current = true
    return () => {
      mounted.current = false
      activeRequest.current?.abort()
      activeRequest.current = null
    }
  }, [])

  function clearFieldError(name) {
    setFieldErrors((previous) => (previous[name] ? { ...previous, [name]: undefined } : previous))
    setError(null)
    setSuccessMessage(null)
  }

  const handleSubmit = async (e) => {
    e.preventDefault()

    if (activeRequest.current || submitting) {
      return
    }

    setError(null)
    setSuccessMessage(null)

    const validation = validateBodyWeightDraft({ logDate, weight })
    setFieldErrors(validation.errors)
    if (!validation.payload) {
      const firstInvalid = ['weight', 'logDate'].find((name) => validation.errors[name])
      if (firstInvalid) {
        e.currentTarget.elements.namedItem(firstInvalid)?.focus()
      }
      return
    }

    const controller = new AbortController()
    activeRequest.current = controller
    setSubmitting(true)
    let saved = false

    try {
      await createBodyWeightLog(validation.payload, { signal: controller.signal })
      if (controller.signal.aborted || !mounted.current) return
      saved = true
      setSuccessMessage('Body weight logged successfully!')
      setWeight('')
      setLogDate(formatLocalCalendarDate())
      setFieldErrors({})
    } catch (err) {
      if (err?.name !== 'AbortError' && !controller.signal.aborted && mounted.current) {
        setError(err instanceof TypeError
          ? 'Cannot reach the server. Check your connection and try again.'
          : err.message || 'Failed to save body weight.')
      }
    } finally {
      if (activeRequest.current === controller) {
        activeRequest.current = null
      }
      if (mounted.current) {
        setSubmitting(false)
      }
    }

    if (saved && mounted.current && !controller.signal.aborted && typeof onWeightAdded === 'function') {
      try {
        onWeightAdded()
      } catch {
        if (mounted.current) {
          setSuccessMessage('Body weight logged, but the list could not refresh. Reload to view the latest entries.')
        }
      }
    }
  }

  return (
    <section className="card body-weight-form-card">
      <h2 className="form-title">Log Body Weight</h2>

      {successMessage && <p className="success-message" role="status">{successMessage}</p>}
      {error && <p className="error-message" role="alert">{error}</p>}

      <form onSubmit={handleSubmit} className="body-weight-form" noValidate aria-busy={submitting}>
        <div className="form-group">
          <label htmlFor="body-weight" className="form-label">
            Weight (kg)
          </label>
          <input
            id="body-weight"
            name="weight"
            type="number"
            value={weight}
            onChange={(e) => {
              setWeight(e.target.value)
              clearFieldError('weight')
            }}
            placeholder="e.g. 72.5"
            className="form-control"
            step="any"
            inputMode="decimal"
            disabled={submitting}
            aria-invalid={Boolean(fieldErrors.weight)}
            aria-describedby={fieldErrors.weight ? 'body-weight-error' : undefined}
            required
          />
          {fieldErrors.weight && (
            <p id="body-weight-error" className="field-error-message" role="alert">
              {fieldErrors.weight}
            </p>
          )}
        </div>

        <div className="form-group">
          <label htmlFor="measurement-date" className="form-label">
            Measurement Date
          </label>
          <input
            id="measurement-date"
            name="logDate"
            type="date"
            value={logDate}
            onChange={(e) => {
              setLogDate(e.target.value)
              clearFieldError('logDate')
            }}
            className="form-control"
            disabled={submitting}
            aria-invalid={Boolean(fieldErrors.logDate)}
            aria-describedby={dateDescribedBy}
            required
          />
          {fieldErrors.logDate && (
            <p id="measurement-date-error" className="field-error-message" role="alert">
              {fieldErrors.logDate}
            </p>
          )}
          {existingCountForDate > 0 && (
            <p id="measurement-date-hint" className="field-hint-message">
              {existingCountForDate === 1
                ? `A measurement is already logged for ${logDate}. Saving will add another entry for this date.`
                : `${existingCountForDate} measurements are already logged for ${logDate}. Saving will add another entry for this date.`}
            </p>
          )}
        </div>

        <button
          type="submit"
          className="submit-button"
          disabled={submitting}
        >
          {submitting ? 'Saving...' : 'Log Weight'}
        </button>
      </form>
    </section>
  )
}

export default BodyWeightForm
