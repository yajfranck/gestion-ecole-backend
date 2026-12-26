package com.galactique.gestionecole.attendance.domain;

public enum AttendanceStatus {
	PRESENT,
	ABSENT,
	/** Élève arrivé en retard : ni compté présent, ni compté absent. */
	LATE
}
