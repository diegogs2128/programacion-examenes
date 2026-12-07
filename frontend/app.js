'use strict';

const API_URL = 'http://127.0.0.1:3000';

const ETIQUETAS = {
  sedeId: 'Sede',
  gradoId: 'Grado',
  cursoId: 'Curso',
  fecha: 'Fecha',
  horaInicio: 'Hora de inicio',
  duracionMinutos: 'Duración',
};

const $ = (selector) => document.querySelector(selector);

const ui = {
  estadoApi: $('#estado-api'),
  filtroSede: $('#filtro-sede'),
  filtroFecha: $('#filtro-fecha'),
  listaMensaje: $('#lista-mensaje'),
  tabla: $('#tabla-examenes'),
  filas: $('#tabla-examenes tbody'),
  formProgramar: $('#form-programar'),
  errorProgramar: $('#error-programar'),
  dialogo: $('#dialogo-editar'),
  formEditar: $('#form-editar'),
  resumenEditar: $('#resumen-editar'),
  errorEditar: $('#error-editar'),
  cerrarEditar: $('#cerrar-editar'),
  aviso: $('#aviso'),
};

const estado = {
  catalogos: { sedes: [], grados: [], cursos: [] },
  examenes: [],
  enEdicion: null,
  consulta: 0,
};

class ErrorApi extends Error {
  constructor(mensaje, codigo = null, errores = []) {
    super(mensaje);
    this.codigo = codigo;
    this.errores = errores;
  }
}

async function api(metodo, ruta, cuerpo) {
  let respuesta;
  try {
    respuesta = await fetch(API_URL + ruta, {
      method: metodo,
      headers: cuerpo ? { 'Content-Type': 'application/json' } : undefined,
      body: cuerpo ? JSON.stringify(cuerpo) : undefined,
    });
  } catch {
    throw new ErrorApi(`No se pudo conectar con el API en ${API_URL}. ¿Está corriendo "sam local start-api"?`);
  }

  const texto = await respuesta.text();
  let datos = null;
  try {
    datos = texto ? JSON.parse(texto) : null;
  } catch {
  }
  if (!respuesta.ok) {
    throw new ErrorApi(
      datos?.mensaje ?? `El API respondió con el estado ${respuesta.status}.`,
      datos?.codigo ?? null,
      datos?.errores ?? [],
    );
  }
  return datos;
}

function textoDeError(error) {
  if (!(error instanceof ErrorApi)) {
    return 'Ocurrió un error inesperado.';
  }
  if (error.codigo === 'DATOS_INVALIDOS' && error.errores.length > 0) {
    return error.errores.map((e) => `${ETIQUETAS[e.campo] ?? e.campo}: ${e.mensaje}`).join(' ');
  }
  return error.message;
}

function hoy() {
  const ahora = new Date();
  const dos = (n) => String(n).padStart(2, '0');
  return `${ahora.getFullYear()}-${dos(ahora.getMonth() + 1)}-${dos(ahora.getDate())}`;
}

function nombreDe(lista, id) {
  return lista.find((item) => item.id === id)?.nombre ?? id;
}

function llenarSelect(select, items) {
  select.replaceChildren(...items.map((item) => new Option(item.nombre, item.id)));
}

function mostrarError(elemento, texto) {
  elemento.textContent = texto;
  elemento.hidden = !texto;
}

let temporizadorAviso;
function avisar(texto) {
  ui.aviso.textContent = texto;
  ui.aviso.hidden = false;
  clearTimeout(temporizadorAviso);
  temporizadorAviso = setTimeout(() => { ui.aviso.hidden = true; }, 4000);
}

async function conBotonOcupado(boton, textoOcupado, tarea) {
  const textoOriginal = boton.textContent;
  boton.disabled = true;
  boton.textContent = textoOcupado;
  try {
    return await tarea();
  } finally {
    boton.disabled = false;
    boton.textContent = textoOriginal;
  }
}

function mensajeDeLista(texto, esError = false) {
  ui.listaMensaje.textContent = texto;
  ui.listaMensaje.classList.toggle('con-error', esError);
}

async function cargarLista() {
  const sedeId = ui.filtroSede.value;
  const fecha = ui.filtroFecha.value;
  if (!sedeId || !fecha) {
    estado.examenes = [];
    pintarLista('Elige una sede y una fecha para ver sus exámenes.');
    return;
  }

  const consulta = ++estado.consulta;
  ui.tabla.hidden = true;
  mensajeDeLista('Cargando exámenes…');
  try {
    const parametros = new URLSearchParams({ sedeId, fecha });
    const examenes = await api('GET', `/examenes?${parametros}`);
    if (consulta !== estado.consulta) return;
    estado.examenes = examenes;
    pintarLista();
  } catch (error) {
    if (consulta !== estado.consulta) return;
    estado.examenes = [];
    pintarLista(textoDeError(error), true);
  }
}

function pintarLista(mensaje = '', esError = false) {
  ui.filas.replaceChildren(...estado.examenes.map(filaDe));
  ui.tabla.hidden = estado.examenes.length === 0;
  if (mensaje) {
    mensajeDeLista(mensaje, esError);
  } else {
    mensajeDeLista(estado.examenes.length === 0 ? 'No hay exámenes en esta sede para la fecha elegida.' : '');
  }
}

function celda(texto, clase) {
  const td = document.createElement('td');
  td.textContent = texto;
  if (clase) td.className = clase;
  return td;
}

function boton(texto, clases, alHacerClic) {
  const elemento = document.createElement('button');
  elemento.type = 'button';
  elemento.className = `boton boton-chico ${clases}`.trim();
  elemento.textContent = texto;
  elemento.addEventListener('click', () => alHacerClic(elemento));
  return elemento;
}

function filaDe(examen) {
  const cancelado = examen.estado === 'CANCELADO';
  const fila = document.createElement('tr');
  fila.classList.toggle('cancelado', cancelado);

  const etiqueta = document.createElement('span');
  etiqueta.className = `etiqueta ${cancelado ? 'etiqueta-cancelado' : 'etiqueta-programado'}`;
  etiqueta.textContent = cancelado ? 'Cancelado' : 'Programado';
  const celdaEstado = celda('', 'celda-estado');
  celdaEstado.append(etiqueta);

  const acciones = celda('', 'acciones-fila');
  if (!cancelado) {
    acciones.append(
      boton('Editar', '', () => abrirEdicion(examen)),
      boton('Cancelar', 'boton-peligro', (elemento) => cancelar(examen, elemento)),
    );
  }

  fila.append(
    celda(`${examen.horaInicio} – ${examen.horaFin}`, 'horario'),
    celda(nombreDe(estado.catalogos.grados, examen.gradoId), 'celda-grado'),
    celda(nombreDe(estado.catalogos.cursos, examen.cursoId), 'celda-curso'),
    celda(`${examen.duracionMinutos} min`, 'celda-duracion'),
    celdaEstado,
    acciones,
  );
  return fila;
}

async function mostrarExamen(examen) {
  ui.filtroSede.value = examen.sedeId;
  ui.filtroFecha.value = examen.fecha;
  await cargarLista();
}

function descripcionDe(examen) {
  const curso = nombreDe(estado.catalogos.cursos, examen.cursoId);
  const grado = nombreDe(estado.catalogos.grados, examen.gradoId);
  return `${curso} de ${grado}`;
}

async function programar(evento) {
  evento.preventDefault();
  const form = ui.formProgramar;
  if (!form.reportValidity()) return;

  mostrarError(ui.errorProgramar, '');
  const datos = new FormData(form);
  const cuerpo = {
    sedeId: datos.get('sedeId'),
    gradoId: datos.get('gradoId'),
    cursoId: datos.get('cursoId'),
    fecha: datos.get('fecha'),
    horaInicio: datos.get('horaInicio'),
    duracionMinutos: Number(datos.get('duracionMinutos')),
  };

  try {
    const examen = await conBotonOcupado(form.querySelector('button[type="submit"]'), 'Programando…',
      () => api('POST', '/examenes', cuerpo));
    avisar(`Examen de ${descripcionDe(examen)} programado de ${examen.horaInicio} a ${examen.horaFin}.`);
    await mostrarExamen(examen);
  } catch (error) {
    mostrarError(ui.errorProgramar, textoDeError(error));
  }
}

function abrirEdicion(examen) {
  estado.enEdicion = examen;
  const form = ui.formEditar;
  form.elements.fecha.value = examen.fecha;
  form.elements.horaInicio.value = examen.horaInicio;
  form.elements.duracionMinutos.value = examen.duracionMinutos;
  ui.resumenEditar.textContent =
    `${descripcionDe(examen)} · ${nombreDe(estado.catalogos.sedes, examen.sedeId)}`;
  mostrarError(ui.errorEditar, '');
  ui.dialogo.showModal();
}

async function guardarEdicion(evento) {
  evento.preventDefault();
  const form = ui.formEditar;
  const examen = estado.enEdicion;
  if (!examen || !form.reportValidity()) return;

  const cambios = {};
  if (form.elements.fecha.value !== examen.fecha) cambios.fecha = form.elements.fecha.value;
  if (form.elements.horaInicio.value !== examen.horaInicio) cambios.horaInicio = form.elements.horaInicio.value;
  if (Number(form.elements.duracionMinutos.value) !== examen.duracionMinutos) {
    cambios.duracionMinutos = Number(form.elements.duracionMinutos.value);
  }
  if (Object.keys(cambios).length === 0) {
    ui.dialogo.close();
    return;
  }

  mostrarError(ui.errorEditar, '');
  try {
    const editado = await conBotonOcupado(form.querySelector('button[type="submit"]'), 'Guardando…',
      () => api('PUT', `/examenes/${encodeURIComponent(examen.id)}`, cambios));
    ui.dialogo.close();
    avisar(`Examen de ${descripcionDe(editado)} actualizado: ${editado.fecha}, de ${editado.horaInicio} a ${editado.horaFin}.`);
    await mostrarExamen(editado);
  } catch (error) {
    mostrarError(ui.errorEditar, textoDeError(error));
  }
}

async function cancelar(examen, botonCancelar) {
  const pregunta = `¿Cancelar el examen de ${descripcionDe(examen)} (${examen.horaInicio} – ${examen.horaFin})?`;
  if (!window.confirm(pregunta)) return;

  try {
    await conBotonOcupado(botonCancelar, 'Cancelando…',
      () => api('DELETE', `/examenes/${encodeURIComponent(examen.id)}`));
    avisar(`Examen de ${descripcionDe(examen)} cancelado.`);
  } catch (error) {
    avisar(textoDeError(error));
  }
  await cargarLista();
}

async function iniciar() {
  const fechaDeHoy = hoy();
  ui.filtroFecha.value = fechaDeHoy;
  ui.formProgramar.elements.fecha.value = fechaDeHoy;
  ui.formProgramar.elements.fecha.min = fechaDeHoy;
  ui.formEditar.elements.fecha.min = fechaDeHoy;

  ui.filtroSede.addEventListener('change', cargarLista);
  ui.filtroFecha.addEventListener('change', cargarLista);
  ui.formProgramar.addEventListener('submit', programar);
  ui.formEditar.addEventListener('submit', guardarEdicion);
  ui.cerrarEditar.addEventListener('click', () => ui.dialogo.close());
  ui.dialogo.addEventListener('close', () => { estado.enEdicion = null; });

  mensajeDeLista('Cargando…');
  try {
    estado.catalogos = await api('GET', '/catalogos');
  } catch (error) {
    ui.estadoApi.textContent = 'Sin conexión con el API';
    ui.estadoApi.classList.add('con-error');
    mensajeDeLista(textoDeError(error), true);
    return;
  }

  ui.estadoApi.textContent = `Conectado a ${API_URL}`;
  llenarSelect(ui.filtroSede, estado.catalogos.sedes);
  llenarSelect(ui.formProgramar.elements.sedeId, estado.catalogos.sedes);
  llenarSelect(ui.formProgramar.elements.gradoId, estado.catalogos.grados);
  llenarSelect(ui.formProgramar.elements.cursoId, estado.catalogos.cursos);
  await cargarLista();
}

iniciar();
