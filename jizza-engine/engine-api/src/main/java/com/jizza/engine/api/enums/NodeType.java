package com.jizza.engine.api.enums;

/**
 * Workflow builder node kinds (R31).
 *
 * <p>{@code PARALLEL} starts every path leaving it; any node with more than one incoming path waits
 * for all of them (paths a branch did not take count as finished), and {@code JOIN} is that same
 * wait as a step of its own. {@code WAIT} pauses a path until a time, {@code SUB_WORKFLOW} runs
 * another workflow as one step, and {@code FOR_EACH} runs another workflow once per item of a list.
 *
 * <p>The built-in actions run without an agent, like Zapier's and Zoho Flow's: {@code APPROVAL}
 * waits for the user to approve or reject (two paths out), {@code HTTP_REQUEST} calls a URL,
 * {@code FILTER} stops its path unless a condition holds, {@code SWITCH} takes the first of several
 * paths whose condition holds, {@code SET_VARIABLE} sets run variables, {@code STORAGE} keeps values
 * between runs, and {@code NOTIFY} tells the user in the app or by email.
 *
 * <p>{@code MCP_TOOL} calls one tool of an MCP server added under Connectors, as
 * {@code CONNECTOR_TOOL} calls a service action, under the same guardrails.
 *
 * <p>{@code SCRIPT} runs a few lines of Jizza script on inputs mapped from earlier steps and gives
 * its declared outputs to later steps, in the same sandbox as formulas.
 *
 * <p>{@code DEVICE_ACTION} runs one action of the device action catalog on one of the person's
 * paired devices (a laptop, a phone) and waits for the device's result without holding a worker.
 *
 * <p>{@code ORG_JOB} does one thing to a job that reached the person in an organization (read it,
 * fill its returns, start, hand back, send back), under the person's own guardrails.
 */
public enum NodeType {
  TRIGGER, CONNECTOR_TOOL, AGENT_STEP, TRANSFORM, BRANCH, HUMAN_INTERVENTION, END,
  PARALLEL, JOIN, WAIT, SUB_WORKFLOW, FOR_EACH,
  APPROVAL, HTTP_REQUEST, FILTER, SWITCH, SET_VARIABLE, STORAGE, NOTIFY, MCP_TOOL, SCRIPT,
  DEVICE_ACTION, ORG_JOB
}
