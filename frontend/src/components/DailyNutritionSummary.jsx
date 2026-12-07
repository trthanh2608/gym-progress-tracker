import { useId, useMemo, useState } from 'react'
import {
  aggregateDailyNutrition,
  formatLocalCalendarDate,
  getAvailableNutritionDates,
} from '../utils/dashboardMetrics'
import './DailyNutritionSummary.css'

const MACRO_FIELDS = [
  { key: 'calories', label: 'Calories', unit: 'kcal' },
  { key: 'protein', label: 'Protein', unit: 'g' },
  { key: 'carbs', label: 'Carbs', unit: 'g' },
  { key: 'fat', label: 'Fat', unit: 'g' },
]

export default function DailyNutritionSummary({
  nutrition,
  defaultDate,
  headingLevel = 3,
  showCollectionState = true,
}) {
  const headingId = useId()
  const dateInputId = useId()
  const todayDate = defaultDate || formatLocalCalendarDate()
  // Selected date intentionally initializes to local today whenever this panel mounts.
  const [selectedDate, setSelectedDate] = useState(todayDate)

  const availableDates = useMemo(
    () => getAvailableNutritionDates(nutrition.records),
    [nutrition.records],
  )
  const latestLoggedDate = availableDates[0] ?? null

  const summary = useMemo(
    () => aggregateDailyNutrition(nutrition.records, selectedDate),
    [nutrition.records, selectedDate],
  )

  if (!showCollectionState && (nutrition.loading || nutrition.error)) {
    return null
  }

  const Heading = headingLevel === 2 ? 'h2' : 'h3'

  return (
    <section
      className="dashboard-panel daily-nutrition-panel"
      aria-labelledby={headingId}
      aria-busy={nutrition.loading}
    >
      <div className="dashboard-panel-header">
        <div>
          <Heading id={headingId} className="daily-nutrition__heading">Daily Nutrition Summary</Heading>
          <p className="dashboard-panel-subtitle">Recorded intake totals for a selected date</p>
        </div>

        <div className="daily-nutrition__controls">
          <div className="daily-nutrition__date-field">
            <label htmlFor={dateInputId} className="daily-nutrition__date-label">Date</label>
            <input
              id={dateInputId}
              type="date"
              className="daily-nutrition__date-input"
              value={selectedDate}
              onChange={(event) => setSelectedDate(event.target.value)}
            />
          </div>

          <div className="daily-nutrition__shortcuts">
            {selectedDate !== todayDate && (
              <button
                type="button"
                className="daily-nutrition__shortcut"
                onClick={() => setSelectedDate(todayDate)}
              >
                Today
              </button>
            )}
            {latestLoggedDate && latestLoggedDate !== selectedDate && (
              <button
                type="button"
                className="daily-nutrition__shortcut"
                onClick={() => setSelectedDate(latestLoggedDate)}
              >
                Latest ({latestLoggedDate})
              </button>
            )}
          </div>
        </div>
      </div>

      {nutrition.loading ? (
        <p className="dashboard-state" role="status">Loading daily nutrition…</p>
      ) : nutrition.error ? (
        <div className="collection-error-row">
          <p className="dashboard-error" role="alert">Could not load daily nutrition.</p>
          <button
            type="button"
            className="dashboard-retry"
            aria-label="Retry daily nutrition"
            onClick={() => nutrition.refresh()}
          >
            Retry
          </button>
        </div>
      ) : !summary.selectedDate ? (
        <p className="dashboard-state">Select a valid calendar date to view daily intake totals.</p>
      ) : summary.entryCount === 0 ? (
        <p className="dashboard-state">
          No nutrition entries logged for {summary.selectedDate}.
        </p>
      ) : (
        <>
          <p className="daily-nutrition__meta">
            {summary.entryCount} {summary.entryCount === 1 ? 'entry' : 'entries'} on{' '}
            <time dateTime={summary.selectedDate}>{summary.selectedDate}</time>
            {summary.incompleteEntries > 0
              ? ` (${summary.incompleteEntries} missing some nutrient values)`
              : ''}
          </p>

          <dl className="daily-nutrition__grid">
            {MACRO_FIELDS.map(({ key, label, unit }) => {
              const total = summary.totals[key]
              return (
                <div key={key} className="daily-nutrition__metric">
                  <dt>{label}</dt>
                  <dd>
                    {total === null ? (
                      <span className="daily-nutrition__unavailable">Unavailable</span>
                    ) : (
                      <strong>{total} {unit}</strong>
                    )}
                  </dd>
                </div>
              )
            })}
          </dl>
        </>
      )}
    </section>
  )
}
