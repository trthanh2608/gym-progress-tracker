import LogEntryDialog from './LogEntryDialog'
import { deleteWorkoutLog } from '../services/api'

export default function WorkoutDeleteDialog({ workout, onDismiss, onSuccess }) {
  const dateLabel = workout.workoutDate ?? 'Date unavailable'

  return (
    <LogEntryDialog
      className="workout-delete-dialog"
      mode="delete"
      title="Delete workout?"
      description={`${workout.exerciseName} · ${dateLabel}`}
      submitLabel="Confirm Delete"
      submittingLabel="Deleting…"
      mutate={(_payload, options) => deleteWorkoutLog(workout.id, options)}
      onDismiss={onDismiss}
      onSuccess={onSuccess}
    >
      <p className="log-dialog-note">
        This will permanently remove the entire workout record from your history and dashboard.
      </p>
    </LogEntryDialog>
  )
}
