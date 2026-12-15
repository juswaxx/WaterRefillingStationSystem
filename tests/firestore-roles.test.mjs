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

test('customer sign-up, private delivery requests, staff confirmation, and product sales', async () => {
  const [admin, operator, shopper, other, courier] = await Promise.all(
    ['Online admin', 'Online staff', 'Online customer', 'Other customer', 'Online delivery'].map(employee),
  );

  await commit('owner', [profile(admin, 'ADMIN'), profile(operator, 'STAFF'),
    profile(courier, 'DELIVERY'), courierListing(courier)]);
  const phone = '09170000001';
  function account(person) {
    const result = write('customer_accounts/' + person.uid, { name: person.name, phone },
      { create: true, timestamp: false });
    result.updateTransforms = [{ fieldPath: 'createdAt', setToServerValue: 'REQUEST_TIME' }];
    return result;
  }
  await commit(shopper.token, [account(other)], 403);
  await commit(operator.token, [account(operator)], 403);
  await commit(shopper.token, [account(shopper)]);
  await commit(other.token, [account(other)]);
  await commit(shopper.token, [profile(shopper, 'ADMIN')], 403);
  await read(other.token, 'customer_accounts/' + shopper.uid, 403);

  const items = ['Purified refill', 'Mineral refill', 'Alkaline refill'].map((productName, index) => ({
    productId: 'online-product-' + index + '-' + suffix,
    productName,
    quantity: index + 1,
    unitPriceCents: 2500 + index * 500,
  }));
  const totalCents = items.reduce((sum, item) => sum + item.quantity * item.unitPriceCents, 0);
  const activeProduct = item => ({
    name: item.productName, description: '', containerSize: '5 gal', priceCents: item.unitPriceCents,
    quantity: 15, lowStockThreshold: 2, active: true, lastStockLogId: '',
  });
  await commit('owner', [
    ...items.map(item => write('products/' + item.productId, activeProduct(item), { create: true })),
    write('products/inactive-' + suffix, { ...activeProduct(items[0]), active: false }, { create: true }),
  ]);
  await read(shopper.token, 'products/inactive-' + suffix, 403);
  await read(shopper.token, 'products', 403);
  const catalog = await request(firestore + ':runQuery', shopper.token, {
    structuredQuery: {
      from: [{ collectionId: 'products' }],
      where: { fieldFilter: { field: { fieldPath: 'active' }, op: 'EQUAL', value: field(true) } },
    },
  });
  assert.ok(catalog.some(result => result.document?.name.endsWith('/' + items[0].productId)));

  const id = 'online-order-' + suffix;
  const requestPath = 'customer_requests/' + id;
  const orderPath = 'orders/' + id;
  const location = 'Demo Block 1, Barangay Lahug, Cebu City';
  const data = { customerUid: shopper.uid, customerName: shopper.name, customerPhone: phone,
    customerAddress: location, type: 'DELIVERY', paymentMethod: 'GCASH', items, totalCents,
    status: 'SUBMITTED' };
  await commit(shopper.token, [write(requestPath, { ...data, customerUid: other.uid }, { create: true })], 403);
  await commit(shopper.token, [write(requestPath, { ...data, customerAddress: '' }, { create: true })], 403);
  await commit(shopper.token, [write(requestPath, {
    ...data, items: [{ ...items[0], unitPriceCents: 1 }], totalCents: 1,
  }, { create: true })], 403);
  await commit(shopper.token, [write(requestPath, data, { create: true })]);
  await read(shopper.token, requestPath);
  await read(other.token, requestPath, 403);
  await read(shopper.token, 'customer_requests', 403);
  const owned = await request(firestore + ':runQuery', shopper.token, {
    structuredQuery: {
      from: [{ collectionId: 'customer_requests' }],
      where: { fieldFilter: {
        field: { fieldPath: 'customerUid' }, op: 'EQUAL', value: field(shopper.uid),
      } },
      orderBy: [{ field: { fieldPath: 'createdAt' }, direction: 'DESCENDING' }],
    },
  });
  assert.ok(owned.some(result => result.document?.name.endsWith('/' + id)));
  await read(operator.token, 'customer_requests');
  const stillInStock = await read(operator.token, 'products/' + items[0].productId);
  assert.equal(stillInStock.fields.quantity.integerValue, '15');

  const { customerUid, status: ignored, ...shared } = data;
  const order = {
    ...shared, online: true, customerId: customerUid, createdBy: operator.uid,
    assignedTo: '', status: 'PENDING', paymentStatus: 'UNPAID', notes: 'Online customer order',
  };
  const confirm = write(requestPath, { status: 'CONFIRMED' }, { merge: true });
  await commit(shopper.token, [confirm], 403);
  await commit(shopper.token, [write(orderPath, order, { create: true })], 403);
  await commit(operator.token, [confirm], 403);

  const stock = items.flatMap(({ productId, quantity }) => {
    const logId = id + '_' + productId + '_DEDUCTION';
    const entry = write('inventory_logs/' + logId, { productId, orderId: id,
      actorUid: operator.uid, reason: 'DEDUCTION', quantityBefore: 15,
      quantityAfter: 15 - quantity, delta: -quantity }, { timestamp: false, create: true });
    entry.updateTransforms = [{ fieldPath: 'createdAt', setToServerValue: 'REQUEST_TIME' }];
    return [write('products/' + productId, { quantity: 15 - quantity, lastStockLogId: logId },
      { merge: true }), entry];
  });
  await commit(operator.token, [write(orderPath, order, { create: true }), ...stock], 403);
  await commit(operator.token, [write(orderPath, order, { create: true }), confirm, ...stock]);
  const created = await read(shopper.token, orderPath);
  assert.equal(created.fields.customerAddress.stringValue, location);
  await read(other.token, orderPath, 403);
  await read(shopper.token, 'orders', 403);
  await read(shopper.token, 'transactions/' + id, 403);
  await read(admin.token, 'transactions/' + id, 404);

  const deliveryPath = 'deliveries/' + id;
  const delivery = { assignedTo: courier.uid, status: 'PROCESSING', customerName: shopper.name,
    customerPhone: phone, customerAddress: location, items, totalCents, notes: order.notes,
    paymentStatus: 'UNPAID', online: true };
  const assignment = write(orderPath, { assignedTo: courier.uid, status: 'PROCESSING' }, { merge: true });
  await commit(admin.token, [assignment], 403);
  await commit(admin.token, [assignment, write(deliveryPath, delivery, { create: true })]);
  await read(shopper.token, deliveryPath, 403);

  function mirror(values) {
    return [write(orderPath, values, { merge: true }), write(deliveryPath, values, { merge: true })];
  }
  await commit(shopper.token, mirror({ status: 'RECEIVED' }), 403);
  await commit(admin.token, mirror({ status: 'OUT_FOR_DELIVERY' }), 403);
  await commit(courier.token, mirror({ status: 'OUT_FOR_DELIVERY' }));
  assert.equal((await read(shopper.token, orderPath)).fields.status.stringValue, 'OUT_FOR_DELIVERY');

  await commit(courier.token, mirror({ status: 'COMPLETED' }), 403);
  await commit(courier.token, mirror({ status: 'RECEIVED' }), 403);
  await commit(other.token, mirror({ status: 'RECEIVED' }), 403);
  await commit(shopper.token, mirror({ status: 'RECEIVED', paymentStatus: 'PAID' }), 403);
  await commit(shopper.token, [write(orderPath, { status: 'RECEIVED' }, { merge: true })], 403);
  await commit(shopper.token, mirror({ status: 'RECEIVED' }));
  assert.equal((await read(courier.token, deliveryPath)).fields.status.stringValue, 'RECEIVED');
  await commit(shopper.token, mirror({ status: 'COMPLETED' }), 403);
  await commit(admin.token, mirror({ status: 'COMPLETED' }), 403);
  await commit(operator.token, mirror({ paymentStatus: 'PAID' }));
  await read(admin.token, 'transactions/' + id, 404);
  const sale = write('transactions/' + id, { items, totalCents, customerName: shopper.name,
    paymentMethod: 'GCASH' }, { create: true, timestamp: false });
  sale.updateTransforms = [{ fieldPath: 'createdAt', setToServerValue: 'REQUEST_TIME' }];
  await commit(courier.token, [...mirror({ status: 'COMPLETED' }), sale]);
  const revenue = await read(admin.token, 'transactions/' + id);
  assert.deepEqual(revenue.fields.items, field(items));
  assert.equal(revenue.fields.totalCents.integerValue, String(totalCents));
  assert.equal((await read(shopper.token, orderPath)).fields.status.stringValue, 'COMPLETED');
  await read(operator.token, 'transactions/' + id, 403);
});
