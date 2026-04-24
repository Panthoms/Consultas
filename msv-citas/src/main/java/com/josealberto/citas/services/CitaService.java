package com.josealberto.citas.services;

import com.josealberto.citas.dto.CitaRequest;
import com.josealberto.citas.dto.CitaResponse;
import com.josealberto.commons.services.CrudService;

public interface CitaService extends CrudService<CitaRequest, CitaResponse> {

	 void actualizarEstadoCita(Long idCita, Long idEstadoCita);
	
	 void medicoTieneCitasAsignadas(Long idMedico);
	 
	 void pacienteTieneCitasAsignadas(Long idPaciente);
	
}
