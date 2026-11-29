--liquibase formatted sql
--changeset finance:20261124-5-remove-apartment-question-completed
ALTER TABLE IF EXISTS apartment_questions DROP COLUMN IF EXISTS completed;
