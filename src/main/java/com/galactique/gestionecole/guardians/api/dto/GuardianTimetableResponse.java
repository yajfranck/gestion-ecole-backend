package com.galactique.gestionecole.guardians.api.dto;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import com.galactique.gestionecole.timetables.application.GuardianTimetable;

public record GuardianTimetableResponse(LocalDate startsOn, LocalDate endsOn, String classroomName, List<Day> days) {
	public record Day(LocalDate date, boolean withinAcademicYear, String nonWorkingDay, List<Lesson> lessons) {
	}

	public record Lesson(LocalTime startTime, LocalTime endTime, String subjectName, String teacherName, String roomCode) {
	}

	public static GuardianTimetableResponse from(GuardianTimetable week) {
		return new GuardianTimetableResponse(week.startsOn(), week.endsOn(), week.classroomName(), week.days().stream()
			.map(day -> new Day(day.date(), day.withinAcademicYear(), day.nonWorkingDay(), day.lessons().stream()
				.map(lesson -> new Lesson(lesson.startTime(), lesson.endTime(), lesson.subjectName(), lesson.teacherName(),
					lesson.roomCode())).toList())).toList());
	}
}
