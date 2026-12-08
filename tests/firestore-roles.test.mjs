import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { test } from 'node:test';

const project = 'demo-waterrefill';
const authHost = process.env.FIREBASE_AUTH_EMULATOR_HOST;
const firestoreHost = process.env.FIRESTORE_EMULATOR_HOST;
const loopback = /^(localhost|127\.0\.0\.1):\d+$/;
assert.ok(loopback.test(authHost) && loopback.test(firestoreHost),
  'Run the tests against both local Firebase emulators.');

const documents = 'projects/' + project + '/databases/(default)/documents';
const firestore = 'http://' + firestoreHost + '/v1/' + documents;
const password = 'Local-Test-Password-17!';
const suffix = randomUUID();

async function request(url, token, body, status = 200) {
  const headers = { 'Content-Type': 'application/json' };
  if (token) headers.Authorization = 'Bearer ' + token;
  const response = await fetch(url, {
    method: body ? 'POST' : 'GET',
    headers,
    body: body ? JSON.stringify(body) : undefined,
  });
  const content = await response.json();
  assert.equal(response.status, status, JSON.stringify(content));
  return content;
}

function authAction(action, body, status) {
  return request('http://' + authHost + '/identitytoolkit.googleapis.com/v1/accounts:' +
    action + '?key=local-waterrefill', null, body, status);
}

function authenticate(action, email, suppliedPassword = password, status) {
  return authAction(action, { email, password: suppliedPassword, returnSecureToken: true }, status);
}

async function employee(label) {
  const email = label.toLowerCase().replaceAll(' ', '-') + '-' + suffix + '@example.test';
  const created = await authenticate('signUp', email);
  await authenticate('signInWithPassword', email, 'Incorrect-Password-17!', 400);
  const session = await authenticate('signInWithPassword', email);
  assert.equal(session.localId, created.localId);
  return { uid: session.localId, token: session.idToken, email, name: label };
}

function field(value) {
  if (Array.isArray(value)) return { arrayValue: { values: value.map(field) } };
  if (typeof value === 'boolean') return { booleanValue: value };
  if (typeof value === 'number') return { integerValue: String(value) };
  if (typeof value === 'object') return { mapValue: { fields: firestoreFields(value) } };
  return { stringValue: value };
}

function firestoreFields(values) {
  return Object.fromEntries(Object.entries(values).map(([key, value]) => [key, field(value)]));
}

function write(path, values, { create = false, merge = false, timestamp = true } = {}) {
  const result = { update: { name: documents + '/' + path, fields: firestoreFields(values) } };
  if (create) result.currentDocument = { exists: false };
  if (merge) result.updateMask = { fieldPaths: Object.keys(values) };
  if (timestamp) {
    result.updateTransforms = [{ fieldPath: 'updatedAt', setToServerValue: 'REQUEST_TIME' }];
    if (create) result.updateTransforms.push({ fieldPath: 'createdAt', setToServerValue: 'REQUEST_TIME' });
  }
  return result;
}

function profile(employee, role) {
  return write('users/' + employee.uid, {
    name: employee.name,
    email: employee.email,
    active: true,
    role,
  }, { create: true });
}

function courierListing(employee) {
  return write('couriers/' + employee.uid, { name: employee.name }, { timestamp: false });
}

function commit(token, writes, status) {
  return request(firestore + ':commit', token, { writes }, status);
}

function read(token, path, status) {
  return request(firestore + '/' + path, token, undefined, status);
}

test('a new employee can set a password from the shared sign-in screen flow', async () => {
  const email = 'new-employee-' + suffix + '@example.test';
  const created = await authenticate('signUp', email, randomUUID() + 'Aa!7');
  await authAction('sendOobCode', { requestType: 'PASSWORD_RESET', email });
  const { oobCodes } = await request('http://' + authHost + '/emulator/v1/projects/' +
    project + '/oobCodes');
  const reset = oobCodes.find(code => code.email === email && code.requestType === 'PASSWORD_RESET');
  assert.ok(reset);
  await authAction('resetPassword', { oobCode: reset.oobCode, newPassword: password });
  const session = await authenticate('signInWithPassword', email);
  assert.equal(session.localId, created.localId);
});

test('station profiles, assignment, delivery isolation, payments, and deactivation', async () => {
  const [admin, staff, driver, other, outsider] = await Promise.all(
    ['Administrator', 'Staff member', 'Delivery employee', 'Other driver', 'Unassigned user'].map(employee),
  );

  await read(outsider.token, 'users/' + outsider.uid, 404);
  await commit(outsider.token, [profile(outsider, 'ADMIN')], 403);
  await commit('owner', [profile(admin, 'ADMIN')]);
  await commit(admin.token, [profile(staff, 'STAFF')]);
  await commit(admin.token, [profile(driver, 'DELIVERY')], 403);
  await commit(admin.token, [profile(driver, 'DELIVERY'), courierListing(driver)]);
  await commit(admin.token, [profile(other, 'DELIVERY'), courierListing(other)]);

  for (const user of [admin, staff, driver]) {
    const data = await read(user.token, 'users/' + user.uid);
    assert.equal(data.fields.active.booleanValue, true);
  }
  await commit(staff.token, [write('users/' + staff.uid, { role: 'ADMIN' }, { merge: true })], 403);
  await commit(staff.token, [profile(outsider, 'STAFF')], 403);
  await commit(admin.token, [write('users/' + admin.uid, { active: false }, { merge: true })], 403);
  await read(admin.token, 'users');
  await read(staff.token, 'users/' + driver.uid, 403);
  await read(driver.token, 'customers', 403);

  const roster = await read(staff.token, 'couriers');
  for (const courier of [driver, other]) {
    const entry = roster.documents.find(document => document.name.endsWith('/' + courier.uid));
    assert.deepEqual(entry?.fields, { name: field(courier.name) });
  }
  await read(driver.token, 'couriers', 403);
  await commit(staff.token, [courierListing(outsider)], 403);
  await commit(admin.token, [courierListing(outsider)], 403);

  const settings = write('settings/station', { name: 'Test station', contactPhone: '' });
  await commit(admin.token, [settings]);
  await read(admin.token, 'settings/station');
  await commit(staff.token, [settings], 403);
  await read(driver.token, 'settings/station', 403);

  const order = 'orders/role-test-' + suffix;
  const delivery = 'deliveries/role-test-' + suffix;
  const deliveryFields = {
    status: 'PENDING',
    customerName: 'Local test customer',
    customerPhone: '09171234567',
    customerAddress: 'Local test street',
    items: [{ productId: 'bottle', productName: 'Bottle', quantity: 1, unitPriceCents: 2500 }],
    totalCents: 2500,
    notes: '',
    paymentStatus: 'UNPAID',
  };
  await commit('owner', [write(order, {
    ...deliveryFields, type: 'DELIVERY', assignedTo: '', paymentMethod: 'CASH',
  }, { create: true })]);

  await commit(staff.token, [
    write(order, { assignedTo: staff.uid }, { merge: true }),
    write(delivery, { ...deliveryFields, assignedTo: staff.uid }, { create: true }),
  ], 403);
  await commit(staff.token, [
    write(order, { assignedTo: driver.uid }, { merge: true }),
    write(delivery, { ...deliveryFields, assignedTo: driver.uid }, { create: true }),
  ]);
  await read(driver.token, delivery);
  await read(other.token, delivery, 403);
  await read(driver.token, 'deliveries', 403);
  await request(firestore + ':runQuery', driver.token, {
    structuredQuery: {
      from: [{ collectionId: 'deliveries' }],
      where: { fieldFilter: {
        field: { fieldPath: 'assignedTo' }, op: 'EQUAL', value: field(driver.uid),
      } },
      orderBy: [{ field: { fieldPath: 'createdAt' }, direction: 'DESCENDING' }],
    },
  });

  function mirrorChange(values) {
    return [write(order, values, { merge: true }), write(delivery, values, { merge: true })];
  }

  await commit(staff.token, mirrorChange({ status: 'PROCESSING' }));
  await commit(other.token, mirrorChange({ status: 'OUT_FOR_DELIVERY' }), 403);
  await commit(driver.token, mirrorChange({ status: 'OUT_FOR_DELIVERY' }));
  await commit(staff.token, mirrorChange({ paymentStatus: 'PAID' }));
  await read(admin.token, 'transactions');
  await read(staff.token, 'transactions', 403);
  await read(driver.token, 'transactions', 403);

  const removeListing = { delete: documents + '/couriers/' + driver.uid };
  await commit(admin.token, [
    write('users/' + driver.uid, { active: false }, { merge: true }),
  ], 403);
  await commit(admin.token, [
    write('users/' + driver.uid, { active: false }, { merge: true }), removeListing,
  ]);
  await read(driver.token, delivery, 403);
  await read(staff.token, 'couriers/' + driver.uid, 404);

  await commit(admin.token, [
    write('users/' + driver.uid, { role: 'STAFF', active: true }, { merge: true }),
  ]);
  await read(driver.token, 'customers');
  await read(driver.token, 'users/' + other.uid, 403);
});
