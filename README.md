# WaterRefill

WaterRefill is a Water Refilling Station Management System for an Event-Driven Programming project. It gives a single station a shared customer directory, inventory, order queue, delivery history, and sales reports. The Android app uses Java, XML layouts, Material Design 3 for Views, AndroidX, RecyclerView, and View Binding. Firebase Authentication handles sign-in and Cloud Firestore stores operational data.

## Roles and features

| Role | Available workflows |
| --- | --- |
| Administrator | View the station dashboard and sales reports, manage team accounts, customers, products, stock, orders, payments, deliveries, and station settings. |
| Staff | View the operational dashboard, manage customers, create and process orders, record payments, monitor inventory, and assign or reassign deliveries. |
| Delivery personnel | View assigned deliveries and contact details, start and finish deliveries, and view delivery history. |
| Customer | Create an account, shop products, request pickup or delivery, track orders, and confirm receipt of deliveries. |

The app has a splash screen, email and password sign-in, password visibility and reset, a persisted Firebase session, and logout confirmation. Navigation reflects the current Firestore role. Employee accounts require an active employee profile. Customers complete their contact profile after signing in. Customer and product deactivation preserves order history. Low-stock alerts use each active product's stored quantity and threshold.

## Android project structure

```text
app/
  src/main/
    java/com/example/waterrefillingstationsystem/
      WaterRefillApplication.java  Firestore memory cache configuration
      activities/                  Sign-in, access gate, and role-aware navigation
      fragments/                   Dashboard, directories, workflows, and sales UI
      adapters/                    RecyclerView row rendering and item selection
      models/                      Order transitions, draft data, report periods, and summaries
      repositories/                Auth calls, Firestore queries, and atomic mutations
      utils/                       UI helpers, form fields, and formatting
    res/
      layout/                      Activity, fragment, dialog, and row layouts
      drawable/                    Vector icons, shapes, and backgrounds
      menu/                        Role-based bottom navigation and account menu
      values/                      Themes, colors, strings, and navigation IDs
    AndroidManifest.xml
  src/test/                         Java unit tests for business behavior
firebase.json                       Emulator and Firestore deployment configuration
firestore.rules                     Role and data-integrity rules
firestore.indexes.json              Composite indexes
gradle/libs.versions.toml            Dependency versions
```

The application ID is `com.example.waterrefillingstationsystem`. The app targets SDK 37, supports Android 7.0 and newer, and uses the existing Gradle wrapper and configured Gradle daemon JDK. The app uses Java source and keeps AGP's built-in Kotlin support enabled so Gradle selects Android variants of Kotlin dependencies. [Android Gradle Plugin documentation](https://developer.android.com/build/migrate-to-built-in-kotlin)

## Connect a Firebase project

1. Open the Firebase console and create or choose a project for this station. Register an Android app with package name `com.example.waterrefillingstationsystem`. Download its `google-services.json` and place it at `app/google-services.json`. Sync Gradle after adding the file. The module applies Google Services when the file exists. The app displays a setup message when Firebase configuration is absent. [Add Firebase to an Android project](https://firebase.google.com/docs/android/setup)
2. In **Authentication → Sign-in method**, enable **Email/Password** and save. [Firebase password authentication](https://firebase.google.com/docs/auth/android/password-auth)
3. In **Firestore Database**, create a **Standard edition** database with ID `(default)`. Choose the database region for your station and start in **Production mode**. [Cloud Firestore setup](https://firebase.google.com/docs/firestore/quickstart)
4. From the repository root, sign in to the Firebase CLI and deploy the included rules and indexes to your project. Replace `YOUR_PROJECT_ID` with the exact Firebase project ID. Wait for the delivery index to finish building before testing assigned deliveries. [Firebase CLI reference](https://firebase.google.com/docs/cli/)

   ```powershell
   npx -y firebase-tools@latest login
   npx -y firebase-tools@latest deploy --only "firestore:rules,firestore:indexes" --project YOUR_PROJECT_ID
   ```

### Create the first administrator

1. In **Authentication → Users**, add the owner's email and a strong initial password, then copy the new account's **UID**.
2. In **Firestore Database → Data**, create the `users` collection if needed. Create a document whose ID is the exact Authentication UID. Add the following fields. For both timestamps, choose the Firestore **timestamp** type and enter the same current date and time.

   | Field | Firestore type | Initial value |
   | --- | --- | --- |
   | `name` | String | Owner's display name |
   | `email` | String | Owner's Authentication email |
   | `role` | String | `ADMIN` |
   | `active` | Boolean | `true` |
   | `createdAt` | Timestamp | Current time |
   | `updatedAt` | Timestamp | Same time as `createdAt` |

3. Run WaterRefill and sign in with the owner account. The privileged console action is needed for the initial profile. The app grants profile administration only to an already-authorized administrator.

### Onboard staff and delivery personnel

1. A WaterRefill administrator opens **More → Team accounts → Add account** and enters the employee’s name, email, and role. Leave the UID blank to create an employee sign-in. For an account that already exists in Firebase Authentication, enter its UID.
2. A new employee uses **Forgot password?** on the shared sign-in screen to set their password. Signing in then opens the dashboard for their assigned role.
3. Administrators can change another employee’s role and deactivate or restore that employee’s station access from **Team accounts**. They can update the station name and contact number under **More → Station settings**.

### Request water from the customer dashboard

1. On the sign-in screen, choose **Create customer account**. Enter your name, phone number, email, and password, then confirm the password. The app saves your customer profile before opening **My orders**. If profile setup is interrupted, use **Retry profile setup** or sign in again to finish.
2. Choose **Place an order**, select up to three products and quantities, and choose pickup or delivery. Enter the street, barangay, and city for delivery. Select a payment method and submit.
3. An administrator or staff member opens **Orders → Online orders** and confirms the request. Confirmation checks the catalog prices and reserves stock before creating a station order. The customer can tap the request in **My orders** to see fulfillment and payment status.
4. Staff records payment when received. After the order is paid and completed, **Sales reports** includes its product quantities and totals. Payment method selection records how the customer plans to pay.

## Firestore data model

Document IDs are the record identifiers. Related records use string IDs, including Firebase Auth UIDs. The app uses Firestore timestamps for event times, integer quantities, and integer PHP centavos for monetary amounts. An order stores the selected customer's contact data and the catalog prices at order creation so later edits preserve the historical record.

| Collection and ID | Fields |
| --- | --- |
| `users/{uid}` | `name`, `email`, `role` (`ADMIN`, `STAFF`, `DELIVERY`), `active` (boolean), `createdAt`, `updatedAt`. The ID is a Firebase Authentication UID. |
| `couriers/{uid}` | `name` (active courier name, mirrored when an administrator changes access). |
| `settings/station` | `name`, `contactPhone` (optional value), `updatedAt` (timestamp). |
| `customer_accounts/{uid}` | Customer-owned `name`, `phone`, and `createdAt`. The UID comes from Firebase Auth. |
| `customer_requests/{id}` | Customer UID and contact snapshot, delivery address, pickup or delivery type, payment method, priced line items, subtotal, status, and timestamps. |
| `customers/{customerId}` | `name`, `phone`, `address`, `active` (boolean), `createdAt` (registration time), `updatedAt`. |
| `products/{productId}` | `name`, `description`, `containerSize`, `priceCents`, `quantity`, `lowStockThreshold`, `active` (boolean), `lastStockLogId`, `createdAt`, `updatedAt`. `lastStockLogId` is empty until the first stock movement. |
| `orders/{orderId}` | `customerId`, `customerName`, `customerPhone`, `customerAddress`, `items` (line item array), `totalCents`, `type`, `paymentMethod`, `paymentStatus`, `status`, `assignedTo` (courier UID or empty string), `notes`, `createdBy` (operator UID), `createdAt`, `updatedAt`. An anonymous walk-in stores an empty customer ID, phone and address. An online order uses the confirmed request ID, stores `online: true`, and uses the customer's Auth UID as `customerId`. |
| `deliveries/{orderId}` | `assignedTo`, `status`, `customerName`, `customerPhone`, `customerAddress`, `items`, `totalCents`, `paymentStatus`, `notes`, `createdAt`, `updatedAt`, and `online` for online orders. This record is created on assignment and updated with the order. |
| `transactions/{orderId}` | `items`, `totalCents`, `customerName`, `paymentMethod`, `createdAt` (when the order satisfies both sale conditions). This record is immutable. |
| `inventory_logs/{eventId}` | `productId`, `orderId` (empty for manual events), `actorUid`, `reason` (`INITIAL`, `ADJUSTMENT`, `DEDUCTION`, `RESTORATION`), `quantityBefore`, `quantityAfter`, `delta`, `createdAt`. Stock movements caused by orders have IDs in the form `<orderId>_<productId>_<reason>`. |

Every item in an `items` array has `productId`, `productName`, `quantity`, and `unitPriceCents`. An order has one to three distinct products. The order total is the sum of each line's price multiplied by its quantity. The app supports `WALK_IN`, `PICKUP`, and `DELIVERY`, with a payment method of `CASH`, `GCASH`, or `BANK_TRANSFER`.

Composite indexes support deliveries filtered by `assignedTo` and online requests filtered by `customerUid`. Both are sorted by `createdAt` descending. Time-range reports use the Firestore index on `transactions.createdAt`.

## Order, stock, and sales behavior

- An order starts **Pending** and **Unpaid**. Saving reserves stock in the same transaction as the order and its inventory log entries. The repository reads the current products, validates availability and the catalog price, and prevents negative stock. Repeating a submitted action reuses its order or event ID.
- A pickup progresses through **Processing → Ready for Pickup → Completed**. An online delivery progresses through **Processing → Out for Delivery → Received by Customer → Completed**. For a delivery entered at the station, the courier confirms handoff directly. Walk-ins can be completed from **Pending** or **Processing**. Eligible unpaid orders can be cancelled and the same transaction restores their reserved stock.
- An administrator or staff member can assign or reassign a pending or processing delivery to an active delivery account. The assignment and subsequent status or payment changes update the delivery mirror in the same Firestore transaction. Delivery personnel can perform the dispatch and completion actions on their own assignments.
- **Record payment** changes **Unpaid** to **Paid**. The sale is recorded when the order becomes both paid and completed, regardless of which event happens first. Its document ID is the order ID, so one order contributes at most one sale. Cancelled and unpaid orders are excluded from revenue.
- Sales reports group by the transaction timestamp in **Asia/Manila**. Today spans the local calendar day, the week runs Monday through Sunday, and the month uses calendar boundaries. Custom ranges include both selected dates. Reports show revenue, completed paid transaction count, transaction details, and best-selling products ranked by units.
- A stock alert appears when an active product's available quantity is at or below its low-stock threshold. Administrators can add or remove stock through audited adjustments and can change product metadata independently of quantity.

## Event-driven architecture

`OnClickListener` handlers initiate sign-in, save forms, change order state, and open filters. `TextWatcher` callbacks clear field errors, filter local lists, and recalculate draft order totals. `OnItemSelectedListener` handles role and order selections, including product choices and status filters. RecyclerView item events open customer, inventory, order, delivery, or transaction details. Confirmation dialogs dispatch the selected action only after confirmation.

Repositories translate actions into Firebase calls. Authentication callbacks restore or transition the session. Firestore transactions implement stock, order, delivery, and sale events. Success and failure callbacks refresh UI state and display feedback. Snapshot events update visible lists, dashboard metrics, and reports as changes arrive. Activities and fragments attach listeners while active and remove them as they stop. The session gate verifies current access on return, and Firestore's local cache is held in memory.

## Security rules

The complete rules are in [firestore.rules](firestore.rules), and [firebase.json](firebase.json) maps the deployment to that file. Rules check the authenticated UID and active role for each protected operation. Staff and delivery personnel can read their own profiles. The courier directory gives operators only names and account IDs for assignment. Only authorized administrators can manage other profiles, read the sales ledger, and edit station settings. Order, inventory, delivery, and sale rules validate their related records within the same atomic operation. Orders can only use active customers and current product data at creation. A courier can query assigned deliveries and access their associated order only while assigned. Client deletion of business records is denied, with customer and product deactivation retaining history. [Firestore rules and atomic writes](https://firebase.google.com/docs/firestore/manage-data/transactions)

## Build and test

In Android Studio, install Android SDK 37 through SDK Manager and sync the project. Run these commands from the repository root on Windows. If the terminal cannot find Java, point `JAVA_HOME` to the bundled `jbr` directory in your Android Studio installation.

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest :app:lintDebug
```

The expected debug APK location is `app/build/outputs/apk/debug/app-debug.apk`. Unit tests cover order transitions, sale eligibility, report aggregation, Manila date boundaries, and role navigation. With an Android emulator or device connected, `.\gradlew.bat :app:connectedDebugAndroidTest` runs the launcher test.

For local rule experiments, the repository defines Authentication and Firestore emulator ports in `firebase.json`. The Android app uses the Firebase project supplied by `google-services.json`. Local emulator clients must explicitly connect to emulator endpoints before making requests. [Connect to the Firestore emulator](https://firebase.google.com/docs/emulator-suite/connect_firestore)

```powershell
npx -y firebase-tools@latest emulators:exec --only "auth,firestore" --project demo-waterrefill "node --test tests/firestore-roles.test.mjs"
```

### Verification results

- The final Gradle run built the debug app and instrumentation APKs, passed all 11 Java unit tests, and completed Android lint.
- The local Firestore Standard emulator passed 38 rule checks. The checks covered three-product reservations and cancellation, exact stock restoration, delivery ownership and status mirroring, one immutable sale per paid and completed order, and access restrictions on roles and sales.
- The API 37 virtual device installed both APKs after a retry. Android's system server crashed, and both WaterRefill and Android Settings timed out during launch on that device. The startup instrumentation result remains unverified.
- Live authentication, delivery, inventory, and sales verification require the station's own Firebase project and deployed rules.

### Functional walkthrough

1. Sign in as the administrator. Create an active product with stock of 10 units and a threshold of 8. Create a customer and provision a staff account and two delivery accounts.
2. As staff, create a pickup for two units. Verify the total and a new low-stock alert at eight units. Cancel the unpaid order. Verify that stock returns to ten and there is no sale.
3. Create a paid walk-in and complete it. Verify one transaction in the administrator's daily report. Create another order and complete it before recording payment. Verify that it appears in sales only after payment.
4. Submit a delivery request as a customer. Confirm it as administrator, then open **Orders → Actions → Assign delivery**. Tap **Start delivery** as the assigned courier. Check **Out for Delivery** in the customer’s order history and tap **Received item** after handoff. Return to the same courier account and tap **Finish delivery**. Verify the administrator sees **Completed** and the second courier cannot see the assignment.
5. Deactivate a customer and a product. Confirm they no longer appear as new order choices and the existing transactions still show their historical details. Try a stock adjustment below zero and verify the inventory is unchanged.
6. Check the report's weekly, monthly, and custom dates. Check session restoration after relaunch, password reset, logout confirmation, and the access gate after a profile is disabled.

## Operational limits

- The data model represents one station per Firebase project. For active delivery profiles created before the courier directory was added, open each profile in **Team accounts** and save it once to populate the assignment list.
- An order has up to three distinct products so every stock movement can be checked within Firestore's atomic rules evaluation limits. An order's line items and contact snapshot are fixed after creation. To correct an unpaid order, cancel it and create a new one.
- Payment recording tracks settlement performed outside the app. Refunds and payment reversals are outside the supported workflow.
- Inventory and order mutations require a network connection. Reports aggregate the records returned in the selected period on the device, so a large station history can increase Firestore reads.
