-- V14 · El expediente deja de ser un solo campo de texto libre: NOM-004-SSA3-2012 exige antecedentes
-- (una vez por paciente, no por nota), signos vitales, diagnóstico y tratamiento en cada nota de
-- evolución. Los antecedentes van en una tabla aparte —se repetirían sin aportar nada si vivieran en
-- cada `nota_consulta`— y el resto se agrega como columnas de la nota existente.

-- Antecedentes del paciente (heredofamiliares, personales patológicos y no patológicos —aquí viven
-- las alergias—): una fila por paciente, igual que `configuracion_tenant` es una fila por
-- organización. Nace en la primera edición que haga un médico, no al dar de alta al paciente, así
-- que las tres columnas de antecedentes son NULL-ables.
CREATE TABLE IF NOT EXISTS historia_clinica (
    id                                      UUID                     DEFAULT gen_random_uuid() NOT NULL,
    paciente_id                             UUID                     NOT NULL,
    antecedentes_heredofamiliares           TEXT,
    antecedentes_personales_patologicos     TEXT,
    antecedentes_personales_no_patologicos  TEXT,
    autor_id                                UUID                     NOT NULL,
    created_at                              TIMESTAMP WITH TIME ZONE DEFAULT NOW() NOT NULL,
    updated_at                              TIMESTAMP WITH TIME ZONE DEFAULT NOW() NOT NULL,
    CONSTRAINT historia_clinica_pkey PRIMARY KEY (id),
    CONSTRAINT uq_historia_clinica_paciente UNIQUE (paciente_id),
    CONSTRAINT historia_clinica_paciente_id_fkey
        FOREIGN KEY (paciente_id) REFERENCES paciente (id),
    CONSTRAINT historia_clinica_autor_id_fkey
        FOREIGN KEY (autor_id) REFERENCES usuario (id)
    );

-- Catálogo CIE-10 de solo lectura: no cuelga de ninguna organización, es el mismo para todas.
CREATE TABLE IF NOT EXISTS cie10_codigo (
    codigo       VARCHAR(10) NOT NULL,
    descripcion  TEXT        NOT NULL,
    CONSTRAINT cie10_codigo_pkey PRIMARY KEY (codigo)
    );

-- Signos vitales "según se requiera" (NOM-004): nullables, una nota puede no traer todos. Diagnóstico
-- y tratamiento son obligatorios en una nota original —el DTO los exige con @NotBlank—, pero
-- nullables en la columna: igual que `cita_id`, una corrección no los recibe (solo enmienda el texto
-- libre de `contenido`) y nace con ellos en null. Una columna por sentencia, como en las migraciones
-- anteriores: ni PostgreSQL ni H2 amplían bien una lista larga de ADD COLUMN en una sola sentencia.
ALTER TABLE nota_consulta ADD COLUMN talla_cm NUMERIC(5, 2);
ALTER TABLE nota_consulta ADD COLUMN peso_kg NUMERIC(5, 2);
ALTER TABLE nota_consulta ADD COLUMN temperatura_c NUMERIC(4, 1);
ALTER TABLE nota_consulta ADD COLUMN ta_sistolica SMALLINT;
ALTER TABLE nota_consulta ADD COLUMN ta_diastolica SMALLINT;
ALTER TABLE nota_consulta ADD COLUMN frecuencia_cardiaca SMALLINT;
ALTER TABLE nota_consulta ADD COLUMN frecuencia_respiratoria SMALLINT;
ALTER TABLE nota_consulta ADD COLUMN diagnostico_cie10 VARCHAR(10);
ALTER TABLE nota_consulta ADD COLUMN diagnostico_texto TEXT;
ALTER TABLE nota_consulta ADD COLUMN tratamiento TEXT;

ALTER TABLE nota_consulta
    ADD CONSTRAINT nota_consulta_diagnostico_cie10_fkey
        FOREIGN KEY (diagnostico_cie10) REFERENCES cie10_codigo (codigo);

-- Catálogo curado de 72 códigos de consulta general, verificados contra una fuente de referencia
-- (no de memoria): cubre lo más frecuente en primer nivel de atención. Se amplía más adelante sin
-- tocar el modelo ni esta migración.
INSERT INTO cie10_codigo (codigo, descripcion) VALUES
    ('J00', 'Rinofaringitis aguda (resfriado común)'),
    ('J01.9', 'Sinusitis aguda, no especificada'),
    ('J02.9', 'Faringitis aguda, no especificada'),
    ('J02.0', 'Faringitis estreptocócica'),
    ('J03.0', 'Amigdalitis estreptocócica'),
    ('J03.9', 'Amigdalitis aguda, no especificada'),
    ('J06.9', 'Infección aguda de las vías respiratorias superiores, no especificada'),
    ('J20.9', 'Bronquitis aguda, no especificada'),
    ('J18.9', 'Neumonía, no especificada'),
    ('J30.4', 'Rinitis alérgica, no especificada'),
    ('J45.9', 'Asma, no especificada'),
    ('U07.1', 'COVID-19, virus identificado'),
    ('A09', 'Diarrea y gastroenteritis de presunto origen infeccioso'),
    ('A08.4', 'Infección intestinal viral, sin otra especificación'),
    ('B82.9', 'Parasitosis intestinal, sin otra especificación'),
    ('K21.9', 'Enfermedad del reflujo gastroesofágico sin esofagitis'),
    ('K29.7', 'Gastritis, no especificada'),
    ('K30', 'Dispepsia'),
    ('K58.9', 'Síndrome del colon irritable sin diarrea'),
    ('K59.0', 'Constipación'),
    ('K76.0', 'Degeneración grasa del hígado, no clasificada en otra parte (hígado graso)'),
    ('R10.4', 'Otros dolores abdominales y los no especificados'),
    ('N39.0', 'Infección de vías urinarias, sitio no especificado'),
    ('N30.0', 'Cistitis aguda'),
    ('N76.0', 'Vaginitis aguda'),
    ('B37.3', 'Candidiasis de la vulva y de la vagina'),
    ('N94.6', 'Dismenorrea, no especificada'),
    ('E28.2', 'Síndrome de ovario poliquístico'),
    ('Z34.9', 'Supervisión de embarazo normal, no especificado'),
    ('Z30.0', 'Consejo y asesoramiento general sobre la anticoncepción'),
    ('I10', 'Hipertensión esencial (primaria)'),
    ('E11.9', 'Diabetes mellitus no insulinodependiente, sin mención de complicación'),
    ('E10.9', 'Diabetes mellitus insulinodependiente, sin mención de complicación'),
    ('E66.9', 'Obesidad, no especificada'),
    ('E78.0', 'Hipercolesterolemia pura'),
    ('E78.5', 'Hiperlipidemia, no especificada'),
    ('E03.9', 'Hipotiroidismo, no especificado'),
    ('E79.0', 'Hiperuricemia sin signos de artritis inflamatoria y enfermedad tofácea'),
    ('D50.9', 'Anemia por deficiencia de hierro, sin otra especificación'),
    ('I83.9', 'Venas varicosas de los miembros inferiores, sin úlcera ni inflamación'),
    ('M54.5', 'Lumbago, no especificado'),
    ('M54.2', 'Cervicalgia'),
    ('M79.1', 'Mialgia'),
    ('M25.5', 'Dolor en articulación'),
    ('M17.9', 'Gonartrosis, no especificada'),
    ('S93.4', 'Esguinces y torceduras del tobillo'),
    ('R51', 'Cefalea'),
    ('G43.9', 'Migraña, no especificada'),
    ('R50.9', 'Fiebre, no especificada'),
    ('F41.1', 'Trastorno de ansiedad generalizada'),
    ('F41.9', 'Trastorno de ansiedad, no especificado'),
    ('F32.9', 'Episodio depresivo, no especificado'),
    ('F43.2', 'Trastornos de adaptación'),
    ('G47.0', 'Trastornos del inicio y del mantenimiento del sueño (insomnios)'),
    ('L70.0', 'Acné vulgar'),
    ('L20.9', 'Dermatitis atópica, de tipo no especificado'),
    ('L30.9', 'Dermatitis, no especificada'),
    ('B35.1', 'Tiña de las uñas'),
    ('B35.3', 'Tiña del pie (tinea pedis)'),
    ('B86', 'Escabiosis'),
    ('H10.9', 'Conjuntivitis, no especificada'),
    ('H66.9', 'Otitis media, no especificada'),
    ('H61.2', 'Cerumen impactado'),
    ('K02.9', 'Caries dental, no especificada'),
    ('K04.0', 'Pulpitis'),
    ('K05.0', 'Gingivitis aguda'),
    ('K05.1', 'Gingivitis crónica'),
    ('K07.4', 'Maloclusión de tipo no especificado'),
    ('K08.1', 'Pérdida de dientes debida a accidente, extracción o enfermedad periodontal local'),
    ('Z00.0', 'Examen médico general'),
    ('Z00.1', 'Control de salud de rutina del niño'),
    ('Z71.3', 'Consulta para instrucción y vigilancia de la dieta');
