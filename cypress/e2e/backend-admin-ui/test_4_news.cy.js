/// <reference types="cypress" />
import { visitAdminUI } from "../../integration-helpers/visitAdminUI";

context("Admin UI News", () => {
  it("Creates, publishes, schedules, orders, and deletes news", () => {
    const suffix = Date.now();
    const datasetId = `NewsDataset${suffix}`;
    const customNewsId = `custom-news-${suffix}`;
    const olderTitle = `Older Cypress News ${suffix}`;
    const olderNewsId = olderTitle.toLowerCase().replaceAll(" ", "-");
    const scheduledTitle = `Scheduled Cypress News ${suffix}`;
    const scheduledNewsId = scheduledTitle.toLowerCase().replaceAll(" ", "-");

    visitAdminUI("datasets");
    cy.get('[data-test-id="entity-name"]').type(`News Dataset ${suffix}`);
    cy.get('[data-test-id="entity-id"]').type(datasetId);
    cy.get('[data-test-id="create-dataset-btn"]').click();
    cy.contains(datasetId);

    visitAdminUI("news");
    cy.contains("h1", "News");
    cy.get('[data-test-id="news-date"]').should("have.value", localDateString(new Date()));

    cy.get('[data-test-id="news-title"]').type("Generated News");
    cy.get('[data-test-id="news-id"]').should("have.value", "generated-news");
    cy.get('[data-test-id="news-id"]').clear().type(customNewsId);
    cy.get('[data-test-id="news-title"]').type(" Updated");
    cy.get('[data-test-id="news-id"]').should("have.value", customNewsId);
    cy.get('[data-test-id="news-description"]').type("First line{enter}Second line");
    cy.get('[data-test-id="news-link"]').type("https://example.com/news");

    cy.get('[data-test-id="news-dataset-input"]').focus();
    cy.contains('[data-test-id="news-dataset-suggestion"]', datasetId).click();
    cy.get('[data-test-id="news-dataset-token"]').should("contain.text", datasetId);
    cy.get('[data-test-id="news-dataset-input"]').type("custom-dataset{enter}");
    cy.get('[data-test-id="news-add-all-datasets"]').click();
    cy.get('[data-test-id="news-dataset-token"]').should("contain.text", datasetId);
    cy.get('[data-test-id="news-dataset-token"]').should("contain.text", "custom-dataset");
    cy.get('[data-test-id="news-dataset-token"]').then(($tokens) => {
      cy.get('[data-test-id="news-add-all-datasets"]').click();
      cy.get('[data-test-id="news-dataset-token"]').should("have.length", $tokens.length);
    });
    cy.get('[data-test-id="news-title"]').click();
    cy.get('[data-test-id="news-dataset-suggestions"]').should("not.be.visible");
    cy.get('[data-test-id="create-news-btn"]').click();

    cy.get(`[data-test-id="news-row-${customNewsId}"]`)
      .should("contain.text", "Generated News Updated")
      .and("contain.text", datasetId)
      .and("contain.text", "custom-dataset");

    cy.get('[data-test-id="news-title"]').type("Duplicate Cypress News");
    cy.get('[data-test-id="news-id"]').clear().type(customNewsId);
    cy.get('[data-test-id="news-description"]').type("Duplicate news draft");
    cy.get('[data-test-id="create-news-btn"]').click();
    cy.get('[data-test-id="toast"].show .toast-body')
      .contains(`Item with id ${customNewsId} already exist`)
      .should("be.visible");
    cy.get('[data-test-id="news-id"]').should("have.value", customNewsId);
    cy.get('[data-test-id="news-description"]').should("have.value", "Duplicate news draft");
    cy.get(`[data-test-id="news-row-${customNewsId}"]`).should("have.length", 1);

    visitAdminUI("news");
    cy.get('[data-test-id="news-title"]').type(olderTitle);
    cy.get('[data-test-id="news-id"]').should("have.value", olderNewsId);
    cy.get('[data-test-id="news-description"]').type("Older news item");
    cy.get('[data-test-id="news-date"]').type("2000-01-01");
    cy.get('[data-test-id="create-news-btn"]').click();
    cy.get(`[data-test-id="news-row-${olderNewsId}"]`)
      .should("exist")
      .and("have.class", "table-warning");
    cy.get(`[data-test-id="news-publication-status-${olderNewsId}"]`)
      .should("have.text", "Not published");

    cy.get('[data-test-id="news-title"]').type(scheduledTitle);
    cy.get('[data-test-id="news-id"]').should("have.value", scheduledNewsId);
    cy.get('[data-test-id="news-description"]').type("Scheduled news item");
    cy.get('[data-test-id="news-date"]').type("2999-12-31");
    cy.get('[data-test-id="news-add-all-datasets"]').click();
    cy.get('[data-test-id="create-news-btn"]').click();
    cy.get(`[data-test-id="news-row-${scheduledNewsId}"]`)
      .should("exist")
      .and("have.class", "table-warning");
    cy.get(`[data-test-id="news-publication-status-${scheduledNewsId}"]`)
      .should("have.text", "Not published yet");

    dismissVisibleToasts();
    cy.get(`[data-test-id="news-row-${customNewsId}"]`).then(($newerRow) => {
      cy.get(`[data-test-id="news-row-${olderNewsId}"]`).then(($olderRow) => {
        expect($newerRow.index()).to.be.lessThan($olderRow.index());
      });
    });

    dismissVisibleToasts();
    cy.on("window:confirm", () => true);
    cy.get(`[data-test-id="delete-news-${olderNewsId}"]`).click();
    cy.get(`[data-test-id="news-row-${olderNewsId}"]`).should("not.exist");
    dismissVisibleToasts();
    cy.get(`[data-test-id="delete-news-${scheduledNewsId}"]`).click();
    cy.get(`[data-test-id="news-row-${scheduledNewsId}"]`).should("not.exist");
    dismissVisibleToasts();
    cy.get(`[data-test-id="delete-news-${customNewsId}"]`).click();
    cy.get(`[data-test-id="news-row-${customNewsId}"]`).should("not.exist");

    visitAdminUI("datasets");
    cy.get(`[data-test-id="delete-btn-${datasetId}"]`).click({ force: true });
    cy.get(`[data-test-id="delete-btn-${datasetId}"]`).should("not.exist");
  });
});

function dismissVisibleToasts() {
  cy.get('[data-test-id="toast"].show').each(($toast) => {
    cy.wrap($toast).find('[data-dismiss="toast"]').click();
  });
}

function localDateString(date) {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}
