import { useId, useMemo } from 'react'
import { summarizeWorkouts } from '../utils/dashboardMetrics'
import './WorkoutInsights.css'

export default function WorkoutInsights({ workouts, workoutHistory, now, stats: providedStats }) {
  const headingId = useId()
  const computedStats = useMemo(
    () => (providedStats ? null : summarizeWorkouts(workouts.records, workoutHistory.records, now)),
    [providedStats, workouts.records, workoutHistory.records, now],
  )
  const stats = providedStats ?? computedStats

  const workoutsReady = !workouts.loading && !workouts.error
  const historyReady = !workoutHistory.loading && !workoutHistory.error

  return (
    <section
      className="dashboard-panel workout-insights-panel"
      aria-labelledby={headingId}
      aria-busy={workouts.loading || workoutHistory.loading}
    >
      <div className="dashboard-panel-header">
        <div>
          <h3 id={headingId}>Workout Insights</h3>
          <p className="dashboard-panel-subtitle">Logs, unique training days (Mon–Sun), and logged sets</p>
        </div>
      </div>

      {workouts.loading ? (
        <p className="dashboard-state" role="status">Loading workout summary…</p>
      ) : workouts.error ? (
        <div className="collection-error-row">
          <p className="dashboard-error" role="alert">Could not load workout insights.</p>
          <button
            type="button"
            className="dashboard-retry"
            aria-label="Retry workout insights"
            onClick={() => workouts.refresh()}
          >
            Retry
          </button>
        </div>
      ) : (
        <dl className="workout-insights__stats">
          <div className="workout-insights__stat">
            <dt>Logs This Week</dt>
            <dd>
              <strong>{stats.logsThisWeek}</strong>
              <span className="workout-insights__sub">of {stats.totalLogs} total logs</span>
            </dd>
          </div>
          <div className="workout-insights__stat">
            <dt>Training Days (Week)</dt>
            <dd>
              <strong>{stats.trainingDaysThisWeek}</strong>
              <span className="workout-insights__sub">{stats.totalTrainingDays} unique days total</span>
            </dd>
          </div>
          <div className="workout-insights__stat">
            <dt>Logged Sets</dt>
            <dd>
              {workoutHistory.loading ? (
                <span className="workout-insights__sub">Loading…</span>
              ) : workoutHistory.error ? (
                <span className="workout-insights__sub">Unavailable</span>
              ) : (
                <>
                  <strong>{stats.totalSets}</strong>
                  <span className="workout-insights__sub">{stats.setsThisWeek} this week</span>
                </>
              )}
            </dd>
          </div>
        </dl>
      )}

      <div className="workout-insights__recent">
        <h4>Recent Activity</h4>
        {workoutHistory.loading ? (
          <p className="dashboard-state" role="status">Loading recent activity…</p>
        ) : workoutHistory.error ? (
          <div className="collection-error-row">
            <p className="dashboard-error" role="alert">Could not load recent workout activity.</p>
            <button
              type="button"
              className="dashboard-retry"
              aria-label="Retry recent workout activity"
              onClick={() => workoutHistory.refresh()}
            >
              Retry
            </button>
          </div>
        ) : historyReady && stats.recentActivity.length === 0 ? (
          <p className="dashboard-state">
            {workoutsReady && stats.totalLogs === 0
              ? 'No workouts logged yet.'
              : 'No workout activity details available.'}
          </p>
        ) : (
          <ul className="workout-insights__list">
            {stats.recentActivity.map((item, idx) => (
              <li key={`${item.id}-${idx}`} className="workout-insights__item">
                <div className="workout-insights__item-main">
                  <span className="workout-insights__exercise">{item.exerciseName}</span>
                  <span className="workout-insights__date">{item.workoutDate}</span>
                </div>
                <span className="workout-insights__sets">
                  {item.setCount} {item.setCount === 1 ? 'set' : 'sets'}
                </span>
              </li>
            ))}
          </ul>
        )}
      </div>
    </section>
  )
}
