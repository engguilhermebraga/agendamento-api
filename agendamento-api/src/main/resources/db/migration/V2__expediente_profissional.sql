-- Expediente próprio de cada profissional. Nulo = usa o expediente geral da clínica
-- (agendamento.horario.inicio/fim). Os dois são preenchidos juntos ou ficam os dois nulos.
alter table profissionais add column horario_inicio time;
alter table profissionais add column horario_fim time;
