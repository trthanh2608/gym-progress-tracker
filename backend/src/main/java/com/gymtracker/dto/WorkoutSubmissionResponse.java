package com.gymtracker.dto;

import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.WorkoutLog;

public class WorkoutSubmissionResponse extends WorkoutResponse {

    public WorkoutSubmissionResponse() {
        super();
    }

    public WorkoutSubmissionResponse(WorkoutLog workoutLog, ExerciseSet exerciseSet) {
        super(workoutLog, exerciseSet);
    }
}
