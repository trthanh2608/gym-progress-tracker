import { useId, useMemo } from 'react'
import { summarizeBodyWeightHistory } from '../utils/sectionInsights'
import './BodyWeightSummary.css'

const DIRECTION_LABELS = {
  increased: 'Increased',
  decreased: 'Decreased',
  stable: 'Stable',
}

function formatChangeLabel(change) {
  if (change > 0) return `+${change} kg`
  return `${change} kg`
}

export default function BodyWeightSummary({ bodyWeights }) {
  const headingId = useId()
  const summary = useMemo(
    () => summarizeBodyWeightHistory(bodyWeights.records),
    [bodyWeights.records],
  )

  if (bodyWeights.loading || bodyWeights.error) {
    return null
  }

  const directionLabel = summary.direction ? DIRECTION_LABELS[summary.direction] : null
  const changeText = summary.change !== null ? formatChangeLabel(summary.change) : null
  const shownDuplicateDates = summary.duplicateDates.slice(0, 3)
  const remainingDuplicateDates = summary.duplicateDates.length - shownDuplicateDates.length

  return (
    <section className="body-weight-summary" aria-labelledby={headingId}>
      <div className="body-weight-summary__header">
        <div>
          <h2 id={headingId} className="body-weight-summary__heading">Body Weight Summary</h2>
          <p className="body-weight-summary__subtitle">
            Latest recorded weigh-in and day-to-day change
          </p>
        </div>
      </div>

      {summary.totalRecords === 0 ? (
        <p className="body-weight-summary__empty">
          No body weight measurements logged yet.
        </p>
      ) : !summary.latest ? (
        <p className="body-weight-summary__empty">
          No valid dated body weight measurements yet ({summary.totalRecords}{' '}
          {summary.totalRecords === 1 ? 'record' : 'records'} in history).
        </p>
      ) : (
        <>
          <p className="body-weight-summary__meta">
            {summary.validDatedCount} valid{' '}
            {summary.validDatedCount === 1 ? 'measurement' : 'measurements'} across{' '}
            {summary.uniqueDaysCount} {summary.uniqueDaysCount === 1 ? 'day' : 'days'}
            {summary.totalRecords > summary.validDatedCount
              ? ` (${summary.totalRecords} total records)`
              : ''}
          </p>

          <dl className="body-weight-summary__grid">
            <div className="body-weight-summary__metric" data-metric="latest">
              <dt>Latest</dt>
              <dd>
                <strong>{summary.latest.weight} kg</strong>
                <span className="body-weight-summary__sub">
                  <time dateTime={summary.latest.date}>{summary.latest.date}</time>
                </span>
              </dd>
            </div>

            <div className="body-weight-summary__metric" data-metric="previous">
              <dt>Previous</dt>
              <dd>
                {summary.previous ? (
                  <>
                    <strong>{summary.previous.weight} kg</strong>
                    <span className="body-weight-summary__sub">
                      <time dateTime={summary.previous.date}>{summary.previous.date}</time>
                    </span>
                  </>
                ) : (
                  <>
                    <span className="body-weight-summary__unavailable">Unavailable</span>
                    <span className="body-weight-summary__sub">Log another day to compare</span>
                  </>
                )}
              </dd>
            </div>

            <div className="body-weight-summary__metric" data-metric="change">
              <dt>Change</dt>
              <dd>
                {changeText !== null && directionLabel !== null ? (
                  <>
                    <strong>{changeText}</strong>
                    <span className="body-weight-summary__direction">{directionLabel}</span>
                  </>
                ) : (
                  <>
                    <span className="body-weight-summary__unavailable">Unavailable</span>
                    <span className="body-weight-summary__sub">Needs two different days</span>
                  </>
                )}
              </dd>
            </div>
          </dl>
        </>
      )}

      {summary.duplicateDates.length > 0 && (
        <div className="body-weight-summary__notice" role="note">
          <p>
            Multiple measurements recorded on the same date. Daily trends use the latest recorded
            entry per day; all records remain in history.
          </p>
          <p className="body-weight-summary__notice-dates">
            {shownDuplicateDates
              .map(({ date, count }) => `${date} (${count} records)`)
              .join(' · ')}
            {remainingDuplicateDates > 0
              ? ` · and ${remainingDuplicateDates} more ${remainingDuplicateDates === 1 ? 'date' : 'dates'}`
              : ''}
          </p>
        </div>
      )}
    </section>
  )
}
