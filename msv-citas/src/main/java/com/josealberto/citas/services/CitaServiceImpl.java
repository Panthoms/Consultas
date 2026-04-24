package com.josealberto.citas.services;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.josealberto.citas.dto.CitaRequest;
import com.josealberto.citas.dto.CitaResponse;
import com.josealberto.citas.entities.Cita;
import com.josealberto.citas.enums.EstadoCita;
import com.josealberto.citas.mappers.CitaMapper;
import com.josealberto.citas.repositories.CitaRepository;
import com.josealberto.commons.clients.MedicoClient;
import com.josealberto.commons.clients.PacienteClient;
import com.josealberto.commons.dto.MedicoResponse;
import com.josealberto.commons.dto.PacienteResponse;
import com.josealberto.commons.enums.DisponibilidadMedico;
import com.josealberto.commons.enums.EstadoRegistro;
import com.josealberto.commons.exceptions.EntidadRelacionadaException;
import com.josealberto.commons.exceptions.RecursoNoEncontradoException;

import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@AllArgsConstructor
@Transactional
@Slf4j
public class CitaServiceImpl implements CitaService {
	
	private final CitaRepository citaRepository;
	private final CitaMapper citaMapper;
	private final MedicoClient medicoClient;
	private final PacienteClient pacienteClient;
	private final List<EstadoCita> ESTADOS_INVALIDOS_REGISTROS_ASIGNADOS = List.of(EstadoCita.PENDIENTE, EstadoCita.CONFIRMADA, EstadoCita.EN_CURSO);
	
	@Override
	@Transactional(readOnly = true)
	public List<CitaResponse> listar() {
		log.info("Listando las citas activas ...");
		return citaRepository.findByEstadoRegistro(EstadoRegistro.ACTIVO).stream()
				.map(cita -> 
					citaMapper.entidadAResponse(
							cita, 
							obtenerPacienteSinEstado(cita.getIdPaciente()), 
							obtenerMedicoSinEstado(cita.getIdMedico()))
				).toList();
		
		/*return citaRepository.findByEstadoRegistro(EstadoRegistro.ACTIVO).stream()
				.map(citaMapper::entidadAResponse).toList();*/
	}
	
	@Override
	@Transactional(readOnly = true)
	public CitaResponse obtenerPorId(Long id) {
		log.info("Buscando cita activa con id {}", id);
		Cita cita = obtenerCitaOException(id);
		return citaMapper.entidadAResponse(cita, 
				obtenerPacienteSinEstado(cita.getIdPaciente()), 
				obtenerMedicoSinEstado(cita.getIdMedico()));
		
		//return citaMapper.entidadAResponse(obtenerCitaOException(id));
	}
	
	
	@Override
	public void medicoTieneCitasAsignadas(Long idMedico) {
		boolean tieneCitas = citaRepository
				.existsByIdMedicoAndEstadoRegistroAndEstadoCitaIn(
						idMedico,
						EstadoRegistro.ACTIVO,
						ESTADOS_INVALIDOS_REGISTROS_ASIGNADOS);
			
		if(tieneCitas)
			throw new EntidadRelacionadaException(
					"No se puede modificar el medico ya que tiene citas con estados: "
					+ ESTADOS_INVALIDOS_REGISTROS_ASIGNADOS);
	}

	@Override
	public void pacienteTieneCitasAsignadas(Long idPaciente) {
		boolean tieneCitas = citaRepository
				.existsByIdPacienteAndEstadoRegistroAndEstadoCitaIn(
						idPaciente,
						EstadoRegistro.ACTIVO,
						ESTADOS_INVALIDOS_REGISTROS_ASIGNADOS);
			
		if(tieneCitas)
			throw new EntidadRelacionadaException(
					"No se puede modificar el paciente ya que tiene citas con estados: "
					+ ESTADOS_INVALIDOS_REGISTROS_ASIGNADOS);
		
	}
	
	@Override
	public CitaResponse registrar(CitaRequest request) {
		log.info("Registrando alumno nuevo...");
		
		// esto valida que el id del medico este activo en el micorservicio de medico
		MedicoResponse medico = obtenerMedicoActivo(request.idMedico());
		
		validarDisponibilidadMedico(medico);
		
		PacienteResponse paciente = obtenerPacienteActivo(request.idPaciente());
		validarMedicoTieneRegistrosAsignados(request.idMedico());
		validarPacienteTieneRegistrosAsignados(request.idPaciente());
		
		Cita cita = citaRepository.save(citaMapper.requestAEntidad(request));
		
		
		cambiarDisponibilidadSegunEstadoCita(cita.getIdMedico(), cita.getEstadoCita());
		
		return citaMapper.entidadAResponse(cita, paciente, medico);
	}
	
	@Override
	public CitaResponse actualizar(CitaRequest request, Long id) {
		Cita cita = obtenerCitaOException(id);
	    log.info("Actualizando cita: {}", cita.getId());

	    Long idMedicoAnterior = cita.getIdMedico();

	    
	    EstadoCita nuevoEstado = request.idEstadoCita() != null ?
	    		EstadoCita.obtenerEstadoCitaPorCodigo(request.idEstadoCita()) : null;

	    if (nuevoEstado == EstadoCita.CANCELADA) {

	        cita.actualizarEstadoCita(nuevoEstado);

	        cambiarDisponibilidadMedico(
	                cita.getIdMedico(),
	                DisponibilidadMedico.DISPONIBLE.getCodigo()
	        );

	        return citaMapper.entidadAResponse(
	                cita,
	                obtenerPacienteActivo(cita.getIdPaciente()),
	                obtenerMedicoActivo(cita.getIdMedico())
	        );
	    }
	    
	    MedicoResponse medicoNuevo = cita.getIdMedico().equals(request.idMedico())
	            ? null : obtenerMedicoActivo(request.idMedico());

	    PacienteResponse pacienteNuevo = cita.getIdPaciente().equals(request.idPaciente())
	            ? null : obtenerPacienteActivo(request.idPaciente());

	    if (medicoNuevo != null)
	        validarDisponibilidadMedico(medicoNuevo);

	    if (pacienteNuevo != null)
	        validarPacienteTieneRegistrosAsignados(request.idPaciente());

	    cita.actualizar(
	            request.idPaciente(),
	            request.idMedico(),
	            request.fechaCita(),
	            request.sintomas()
	    );

	    if (nuevoEstado == EstadoCita.CONFIRMADA) {
	        cita.actualizarEstadoCita(nuevoEstado);
	    } else throw new IllegalStateException("La cita con estado " + cita.getEstadoCita() + " solo puede cambiar a "
	    		+ EstadoCita.CONFIRMADA + " o " + EstadoCita.CANCELADA);

	    if (medicoNuevo != null) {
	        cambiarDisponibilidadMedico(
	                idMedicoAnterior,
	                DisponibilidadMedico.DISPONIBLE.getCodigo()
	        );
	    }

	    cambiarDisponibilidadSegunEstadoCita(
	            cita.getIdMedico(),
	            cita.getEstadoCita()
	    );

	    log.info("Cita actualizada: {}", cita.getId());

	    return citaMapper.entidadAResponse(
	            cita,
	            obtenerPacienteActivo(cita.getIdPaciente()),
	            obtenerMedicoActivo(cita.getIdMedico())
	    );
	
	}
	
	@Override
	public void actualizarEstadoCita(Long idCita, Long idEstadoCita) {
		Cita cita = obtenerCitaOException(idCita);
		log.info("Actualizando el estado de la cita con id {}", idCita);
		EstadoCita estadoCita = EstadoCita.obtenerEstadoCitaPorCodigo(idEstadoCita);
		cita.actualizarEstadoCita(estadoCita);
		
		cambiarDisponibilidadSegunEstadoCita(cita.getIdMedico(), cita.getEstadoCita());
		
		log.info("Estadod e la cita {} actualizado correctamente {}", cita.getId());	
	}
	
	@Override
	public void eliminar(Long id) {
		Cita cita = obtenerCitaOException(id);
		log.info("Eliminando la cita con id {}", id);
		
		//cambiarDisponibilidadSegunEstadoCita(id, EstadoCita.CANCELADA);
		
		cita.eliminar(); 
		if(cita.getEstadoCita() == EstadoCita.PENDIENTE) {
			cambiarDisponibilidadMedico(cita.getIdMedico(), DisponibilidadMedico.DISPONIBLE.getCodigo());
		}
		
		log.info("La cita con id {} ha sido eliminada exitosamente");
	}
	
	private Cita obtenerCitaOException(Long id) {
        log.info("Buscando cita Activa con id: {}", id);
        return citaRepository.findByIdAndEstadoRegistro(id, EstadoRegistro.ACTIVO).orElseThrow(
                () -> new RecursoNoEncontradoException("Cita no encontrada con id: " + id));
    }
	
	
	private MedicoResponse obtenerMedicoSinEstado(Long idMedico) {
		 log.info("Buscando medico sin estado con id: {} en el servicio remoto", idMedico);
        return medicoClient.obtenerMedicoPorIdSinEstado(idMedico); 
    }
	
	private MedicoResponse obtenerMedicoActivo(Long idMedico) {
		 log.info("Buscando medico activo con id {} en el servicio remoto", idMedico);
        return medicoClient.obtenerMedicoActivoPorId(idMedico); 
    }
	
	private PacienteResponse obtenerPacienteSinEstado(Long id) {
		 log.info("Buscando medico sin estado con id: {} en el servicio remoto", id);
       return pacienteClient.obtenerPacientePorIdSinEstado(id); 
   }
	
	private PacienteResponse obtenerPacienteActivo(Long id) {
		 log.info("Buscando medico activo con id {} en el servicio remoto", id);
       return pacienteClient.obtenerPacienteActivoPorId(id); 
	}

	private void validarMedicoTieneRegistrosAsignados(Long idMedico) {
		if(citaRepository.existsByIdMedicoAndEstadoRegistroAndEstadoCitaIn(
				idMedico, EstadoRegistro.ACTIVO,ESTADOS_INVALIDOS_REGISTROS_ASIGNADOS))
			throw new IllegalArgumentException(
					"No se puede rreasignar la cita ya que el medico solo puede tener uan cita activa con los estados : " 
			+ ESTADOS_INVALIDOS_REGISTROS_ASIGNADOS);
	}
	
	private void validarPacienteTieneRegistrosAsignados(Long idPaciente) {
		if(citaRepository.existsByIdPacienteAndEstadoRegistroAndEstadoCitaIn(
				idPaciente,EstadoRegistro.ACTIVO, ESTADOS_INVALIDOS_REGISTROS_ASIGNADOS))
			throw new IllegalArgumentException(
					"No se puede rreasignar la cita ya que el paciente solo puede tener uan cita activa con los estados : " 
			+ ESTADOS_INVALIDOS_REGISTROS_ASIGNADOS);
	}
	
	private void validarDisponibilidadMedico(MedicoResponse medico) {
		log.info("Validando si el medico se encuentra en estado: {}", DisponibilidadMedico.DISPONIBLE);
		if(!DisponibilidadMedico.DISPONIBLE.getDescripcion().equalsIgnoreCase(medico.disponibilidad()))
			throw new IllegalStateException("El medico no se encuntra en estado: " + DisponibilidadMedico.DISPONIBLE);
	}
	
	private void cambiarDisponibilidadSegunEstadoCita(Long idMedico, EstadoCita estadoCita) {
		switch(estadoCita) {
		case PENDIENTE, CONFIRMADA ->
			cambiarDisponibilidadMedico(idMedico, DisponibilidadMedico.NO_DISPONIBLE.getCodigo());
		
		case EN_CURSO-> 
			cambiarDisponibilidadMedico(idMedico, DisponibilidadMedico.EN_CONSULTA.getCodigo());
		
		case FINALIZADA, CANCELADA -> 
			cambiarDisponibilidadMedico(idMedico, DisponibilidadMedico.DISPONIBLE.getCodigo());
		}
	}
   
	private void cambiarDisponibilidadMedico(Long idMedico, Long idDisponibilidad) {
		log.info("Actualizando disponibilioadad del medico con id{} a {}",
				idMedico, DisponibilidadMedico.obtenerDisponibilidadPorCodigo(idDisponibilidad))
		;
		medicoClient.actualizarDisponibilidadMedico(idMedico, idDisponibilidad );
	}
	
	private void estadoMedicoDisponible(Long idMedico, Long id) {
		if(citaRepository.existsByIdMedicoAndEstadoRegistroAndEstadoCitaInAndIdNot(idMedico, EstadoRegistro.ACTIVO,ESTADOS_INVALIDOS_REGISTROS_ASIGNADOS , id))
			throw new IllegalStateException("EL medico no se encuentra disponible para atender la cita");
	}
	                 
	
	private void estadoPacienteDsiponibilidad(Long idPaciente, Long id) {
		if(citaRepository.existsByIdPacienteAndEstadoRegistroAndEstadoCitaInAndIdNot(idPaciente, EstadoRegistro.ACTIVO,ESTADOS_INVALIDOS_REGISTROS_ASIGNADOS , id))
			throw new IllegalStateException("EL paciente ya se encuentra con una cita registradta");
	}
	
} 
