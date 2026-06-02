package cafemain;

import java.util.concurrent.Semaphore;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.Condition;

public class Cafe {

    // -----------------------------------------------------------------------
    // Machines (binary semaphores - only 1 of each)
    // -----------------------------------------------------------------------
    private final Semaphore espressoMachine  = new Semaphore(1, true); // fair
    private final Semaphore milkFrother      = new Semaphore(1, true); // fair
    private final Semaphore juiceTap         = new Semaphore(1, true); // fair

    // -----------------------------------------------------------------------
    // Tables: 5 tables, each with 2 chairs.
    // occupancy[i] = number of customers currently at table i (0-4)
    // -----------------------------------------------------------------------
    private final int[] tableOccupancy = new int[5];          // 0..2 per table
    private final ReentrantLock tableLock = new ReentrantLock(true);
    private final Condition chairAvailable = tableLock.newCondition();

    // Total seats available counter (atomic for quick checks)
    private final AtomicInteger totalSeatsAvailable = new AtomicInteger(10); // 5 tables x 2

    // -----------------------------------------------------------------------
    // Waiting area: max 5 people can wait (if >5 waiting, new customer leaves)
    // Queue is ordered by arrival sequence number (PriorityBlockingQueue)
    // -----------------------------------------------------------------------
    private final AtomicInteger waitingCount = new AtomicInteger(0);
    private static final int MAX_WAITING = 5;

    // Order queue ordered by customer arrival number (lowest = longest waiting)
    private final PriorityBlockingQueue<Customer> orderQueue =
            new PriorityBlockingQueue<>(20);

    // -----------------------------------------------------------------------
    // Standing queue: customers waiting for a seat, ordered by stand time
    // -----------------------------------------------------------------------
    private final PriorityBlockingQueue<Customer> standingQueue =
            new PriorityBlockingQueue<>(20,
                    (a, b) -> Long.compare(a.getStandStartTime(), b.getStandStartTime()));

    // -----------------------------------------------------------------------
    // Barista coordination: baristas sleep on this condition when idle
    // -----------------------------------------------------------------------
    private final ReentrantLock baristaLock = new ReentrantLock(true);
    private final Condition customerArrived = baristaLock.newCondition();
    private int sleepingBaristas = 0;

    // -----------------------------------------------------------------------
    // Cafe open/closed flag
    // -----------------------------------------------------------------------
    private volatile boolean cafeOpen = true;

    // -----------------------------------------------------------------------
    // Daily sales tracking (AtomicInteger: thread-safe without synchronization)
    // -----------------------------------------------------------------------
    private final AtomicInteger cappuccinoCount = new AtomicInteger(0);
    private final AtomicInteger espressoCount   = new AtomicInteger(0);
    private final AtomicInteger juiceCount      = new AtomicInteger(0);

    // -----------------------------------------------------------------------
    // Machine availability: public methods with logging
    // -----------------------------------------------------------------------

    /**
     * Acquire the espresso machine. Blocks until available.
     * Uses Semaphore.acquire() - thread suspends until machine is free.
     */
    public void acquireEspressoMachine(String baristaName) throws InterruptedException {
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + baristaName + ": Attempting to acquire Espresso Machine"
                + " [Available: " + (espressoMachine.availablePermits() == 1 ? "YES" : "NO") + "]");
        espressoMachine.acquire();
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + baristaName + ": Espresso Machine ACQUIRED.");
    }

    /** Release the espresso machine. */
    public void releaseEspressoMachine(String baristaName) {
        espressoMachine.release();
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + baristaName + ": Espresso Machine RELEASED.");
    }

    
     
    public void acquireMilkFrother(String baristaName) throws InterruptedException {
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + baristaName + ": Attempting to acquire Milk Frother"
                + " [Available: " + (milkFrother.availablePermits() == 1 ? "YES" : "NO") + "]");
        milkFrother.acquire();
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + baristaName + ": Milk Frother ACQUIRED.");
    }

   
    public void releaseMilkFrother(String baristaName) {
        milkFrother.release();
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + baristaName + ": Milk Frother RELEASED.");
    }

    /**
     * Acquire the juice tap. Blocks until available.
     */
    public void acquireJuiceTap(String baristaName) throws InterruptedException {
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + baristaName + ": Attempting to acquire Juice Tap"
                + " [Available: " + (juiceTap.availablePermits() == 1 ? "YES" : "NO") + "]");
        juiceTap.acquire();
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + baristaName + ": Juice Tap ACQUIRED.");
    }

    /** Release the juice tap. */
    public void releaseJuiceTap(String baristaName) {
        juiceTap.release();
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + baristaName + ": Juice Tap RELEASED.");
    }

    // -----------------------------------------------------------------------
    // Waiting area management
    // -----------------------------------------------------------------------

    /**
     * Try to enter the cafe waiting area.
     * Returns true if customer can wait, false if >5 already waiting (customer leaves).
     * Uses AtomicInteger.get() for a quick check; actual admission is synchronized
     * via incrementAndGet with a rollback if over limit.
     */
    public boolean tryEnterWaitingArea(Customer customer) {
        int prev = waitingCount.getAndUpdate(n -> n < MAX_WAITING ? n + 1 : n);
        if (prev >= MAX_WAITING) {
            System.out.println(Thread.currentThread().getName()
                    + ": " + Cafetimer.elapsed()
                    + ": Customer" + customer.getId()
                    + ": Cafe is too full (" + prev + " waiting). Leaving immediately!");
            return false;
        }
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": Customer" + customer.getId()
                + ": Entered cafe and is waiting. (Waiting count: " + (prev + 1) + ")");
        return true;
    }

    /** Decrement waiting count when a customer moves to be served or leaves. */
    public void leaveWaitingArea() {
        waitingCount.decrementAndGet();
    }

    // -----------------------------------------------------------------------
    // Order queue (ordered by customer arrival number)
    // -----------------------------------------------------------------------

    /** Customer joins the order queue. */
    public void joinOrderQueue(Customer customer) {
        orderQueue.offer(customer);
        wakeOneBarista();   // wake a barista to take the order
    }

    /**
     * Barista polls the order queue for the next customer.
     * Returns null if queue is empty.
     */
    public Customer pollOrderQueue() {
        return orderQueue.poll();
    }

    /** Returns true if there is at least one customer waiting to order. */
    public boolean hasWaitingCustomers() {
        return !orderQueue.isEmpty();
    }

    // -----------------------------------------------------------------------
    // Barista sleep / wake mechanism (ReentrantLock + Condition)
    // -----------------------------------------------------------------------

    /**
     * Barista goes to sleep waiting for a customer.
     * Uses Condition.await() which atomically releases the lock and suspends the thread.
     * The barista will be woken by wakeOneBarista() when a customer arrives.
     */
    public void baristaGoSleep(String baristaName) throws InterruptedException {
        baristaLock.lock();
        try {
            sleepingBaristas++;
            System.out.println(Thread.currentThread().getName()
                    + ": " + Cafetimer.elapsed()
                    + ": " + baristaName + ": No customers. Going to sleep. "
                    + "(Sleeping baristas: " + sleepingBaristas + ")");
            // Barista sleeps until signalled or cafe closes
            while (!hasWaitingCustomers() && cafeOpen) {
                customerArrived.await();
            }
            sleepingBaristas--;
            System.out.println(Thread.currentThread().getName()
                    + ": " + Cafetimer.elapsed()
                    + ": " + baristaName + ": Woken up! Time to serve.");
        } finally {
            baristaLock.unlock();
        }
    }

    /**
     * Wake one sleeping barista when a customer arrives.
     * Uses Condition.signal() to notify one waiting thread.
     */
    public void wakeOneBarista() {
        baristaLock.lock();
        try {
            if (sleepingBaristas > 0) {
                customerArrived.signal();
            }
        } finally {
            baristaLock.unlock();
        }
    }

    /**
     * Called when cafe closes - wake all sleeping baristas so they can exit.
     * Uses Condition.signalAll() to wake all waiting threads.
     */
    public void close() {
        cafeOpen = false;
        baristaLock.lock();
        try {
            customerArrived.signalAll();
        } finally {
            baristaLock.unlock();
        }
        // Also signal chair availability so any standing customers unblock
        tableLock.lock();
        try {
            chairAvailable.signalAll();
        } finally {
            tableLock.unlock();
        }
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": Cafe is now CLOSED to new customers.");
    }

    /** Returns false when cafe is closed and baristas should stop. */
    public boolean isCafeOpen() {
        return cafeOpen;
    }

    // -----------------------------------------------------------------------
    // Table / seating management
    // -----------------------------------------------------------------------

    /**
     * Try to find a seat for the customer.
     * Additional requirement: Some customers don't like sharing - they wait
     * up to their 'maxWaitForPrivateTable' ms for a table to themselves.
     * If that time expires, they share any available seat.
     *
     * Uses ReentrantLock + Condition to block standing customers.
     * The standing queue is ordered by stand-start time (longest standing first).
     *
     * Returns the table number (1-5) where the customer sits, or -1 if they left.
     */
    public int findSeat(Customer customer) throws InterruptedException {
        tableLock.lock();
        try {
            // Register in standing queue
            customer.setStandStartTime(System.currentTimeMillis());
            standingQueue.offer(customer);
            System.out.println(Thread.currentThread().getName()
                    + ": " + Cafetimer.elapsed()
                    + ": Customer" + customer.getId()
                    + ": Standing, waiting for a seat. (Standing queue size: "
                    + standingQueue.size() + ")");

            long deadline = System.currentTimeMillis() + customer.getMaxWaitForPrivateTable();

            while (true) {
                // Only the head of the standing queue gets a seat next
                Customer head = standingQueue.peek();
                if (head != null && head.getId() == customer.getId()) {
                    // This customer is next in line - try to find a seat
                    if (customer.prefersPrivateTable()) {
                        long remaining = deadline - System.currentTimeMillis();
                        if (remaining > 0) {
                            // Try to find an empty table
                            int emptyTable = findEmptyTable();
                            if (emptyTable >= 0) {
                                seatCustomer(customer, emptyTable);
                                standingQueue.poll();
                                return emptyTable + 1;
                            }
                            // No empty table - wait for a change
                            chairAvailable.awaitNanos(remaining * 1_000_000L);
                            // Check if preference time expired
                            if (System.currentTimeMillis() >= deadline) {
                                customer.setPrefersPrivateTable(false);
                                System.out.println(Thread.currentThread().getName()
                                        + ": " + Cafetimer.elapsed()
                                        + ": Customer" + customer.getId()
                                        + ": Waited long enough. Now willing to share a table.");
                            }
                        } else {
                            customer.setPrefersPrivateTable(false);
                            System.out.println(Thread.currentThread().getName()
                                    + ": " + Cafetimer.elapsed()
                                    + ": Customer" + customer.getId()
                                    + ": Waited long enough. Now willing to share a table.");
                        }
                    } else {
                        // Will share - find any available seat
                        int anyTable = findAnyAvailableTable();
                        if (anyTable >= 0) {
                            seatCustomer(customer, anyTable);
                            standingQueue.poll();
                            return anyTable + 1;
                        }
                        // No seats at all - wait
                        chairAvailable.await();
                    }
                } else {
                    // Not at head of queue - wait for signal
                    chairAvailable.await();
                }

                // Extra points: tired customers leave after 10 seconds of standing
                if (customer.isTired()) {
                    standingQueue.remove(customer);
                    System.out.println(Thread.currentThread().getName()
                            + ": " + Cafetimer.elapsed()
                            + ": Customer" + customer.getId()
                            + ": Got tired of standing and is leaving!");
                    return -1;
                }
            }
        } finally {
            tableLock.unlock();
        }
    }

    /** Find an empty table (0 occupants). Returns index or -1. */
    private int findEmptyTable() {
        for (int i = 0; i < 5; i++) {
            if (tableOccupancy[i] == 0) return i;
        }
        return -1;
    }

    /** Find any table with at least 1 free chair. Returns index or -1. */
    private int findAnyAvailableTable() {
        for (int i = 0; i < 5; i++) {
            if (tableOccupancy[i] < 2) return i;
        }
        return -1;
    }

    /** Seat the customer at the given table index. */
    private void seatCustomer(Customer customer, int tableIndex) {
        tableOccupancy[tableIndex]++;
        totalSeatsAvailable.decrementAndGet();
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": Customer" + customer.getId()
                + ": Seated at Table " + (tableIndex + 1)
                + " (Occupancy: " + tableOccupancy[tableIndex] + "/2).");
    }

    /**
     * Customer vacates their seat at the given table.
     * Signals waiting standing customers that a seat is free.
     */
    public void vacateSeat(Customer customer, int tableNumber) {
        tableLock.lock();
        try {
            int idx = tableNumber - 1;
            tableOccupancy[idx]--;
            totalSeatsAvailable.incrementAndGet();
            System.out.println(Thread.currentThread().getName()
                    + ": " + Cafetimer.elapsed()
                    + ": Customer" + customer.getId()
                    + ": Left Table " + tableNumber
                    + " (Occupancy: " + tableOccupancy[idx] + "/2).");
            // Signal all standing customers so the next in queue can try
            chairAvailable.signalAll();
        } finally {
            tableLock.unlock();
        }
    }

    /**
     * Signals all threads blocked in findSeat() so they can re-check the tired flag.
     * Called by the customer's tired timer thread.
     */
    public void signalStandingQueue() {
        tableLock.lock();
        try {
            chairAvailable.signalAll();
        } finally {
            tableLock.unlock();
        }
    }

    // -----------------------------------------------------------------------
    // Sales tracking
    // -----------------------------------------------------------------------

    public void recordSale(String drinkType) {
        switch (drinkType) {
            case "Cappuccino": cappuccinoCount.incrementAndGet(); break;
            case "Espresso":   espressoCount.incrementAndGet();   break;
            case "Juice":      juiceCount.incrementAndGet();      break;
        }
    }

    /** Print the daily summary of drinks and revenue. */
    public void printDailySummary() {
        int cap = cappuccinoCount.get();
        int esp = espressoCount.get();
        int jui = juiceCount.get();
        double revenue = (cap * 9.0) + (esp * 6.0) + (jui * 7.0);

        System.out.println("\n" + Thread.currentThread().getName()
                + ": ========== DAILY SALES SUMMARY ==========");
        System.out.println(Thread.currentThread().getName()
                + ": Cappuccinos sold : " + cap + " x RM9.00 = RM" + String.format("%.2f", cap * 9.0));
        System.out.println(Thread.currentThread().getName()
                + ": Espressos sold   : " + esp + " x RM6.00 = RM" + String.format("%.2f", esp * 6.0));
        System.out.println(Thread.currentThread().getName()
                + ": Juices sold      : " + jui + " x RM7.00 = RM" + String.format("%.2f", jui * 7.0));
        System.out.println(Thread.currentThread().getName()
                + ": Total revenue    : RM" + String.format("%.2f", revenue));
        System.out.println(Thread.currentThread().getName()
                + ": ==========================================");
    }
}
