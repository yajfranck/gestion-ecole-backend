package com.galactique.gestionecole.timetables.application;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** Semaine de cours montrée à la famille : libellés seulement. {@code classroomName} est null sans salle attribuée. */
public record GuardianTimetable(LocalDate startsOn, LocalDate endsOn, String classroomName, List<Day> days) {
	public GuardianTimetable {
		days = List.copyOf(days);
	}

	public record Day(LocalDate date, boolean withinAcademicYear, String nonWorkingDay, List<Lesson> lessons) {
		public Day {
			lessons = List.copyOf(lessons);
		}
	}

	/** {@code teacherName} et {@code roomCode} sont null s'ils ne sont pas renseignés. */
	public record Lesson(LocalTime startTime, LocalTime endTime, String subjectName, String teacherName, String roomCode) {
	}
}
