package cafemain;

import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.Condition;


public class Customer implements Runnable, Comparable<Customer> {

    private final int id;
    private final Cafe cafe;

    // Arrival sequence number used for ordering in the priority queue (FIFO)
    private final long arrivalSequence;
    private static final java.util.concurrent.atomic.AtomicLong sequenceCounter
            = new java.util.concurrent.atomic.AtomicLong(0);

    // The drink this customer orders (determined at creation time)
    private final String order;

    // Drink-ready notification: ReentrantLock + Condition
    // Barista calls drinkReady(), customer blocks on drinkCondition.await()
    private final ReentrantLock drinkLock = new ReentrantLock();
    private final Condition drinkCondition = drinkLock.newCondition();
    private volatile boolean isDrinkReady = false;
    private String drinkType;   // set by barista when ready

    // Seating preferences
    private boolean prefersPrivateTable;         // does this customer dislike sharing?
    private final long maxWaitForPrivateTable;   // how long they'll wait for a private table (ms)

    // Standing queue position - set when customer starts standing
    private volatile long standStartTime = Long.MAX_VALUE;

    // Tired flag - extra points requirement: standing customers leave after 10 seconds
    private volatile boolean tired = false;

    // Table number where customer is seated (-1 if not seated)
    private int seatedAtTable = -1;

    // Drink consumption time (3-6 seconds)
    private final long drinkTimeMs;

    public Customer(int id, Cafe cafe) {
        this.id              = id;
        this.cafe            = cafe;
        this.arrivalSequence = sequenceCounter.incrementAndGet();

        // Assign order: 70% Cappuccino, 20% Espresso, 10% Juice
        double roll = Math.random() * 100;
        if (roll < 70) {
            this.order = "Cappuccino";
        } else if (roll < 90) {
            this.order = "Espresso";
        } else {
            this.order = "Juice";
        }

        // Random drink consumption time: 3-6 seconds
        this.drinkTimeMs = (3 + (long)(Math.random() * 4)) * 1000L;

        // 40% of customers prefer a private table; they wait 3-6 seconds before sharing
        this.prefersPrivateTable     = Math.random() < 0.4;
        this.maxWaitForPrivateTable  = (3 + (long)(Math.random() * 4)) * 1000L;
    }

    @Override
    public void run() {
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": Customer" + id + ": Arrived at GoGo Coffee Cafe.");

        // Step 1: Try to enter the waiting area
        if (!cafe.tryEnterWaitingArea(this)) {
            // Too many people waiting - leave
            return;
        }

        // Step 2: Join the order queue (wake a barista)
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": Customer" + id + ": Joined order queue. Order: " + order);
        cafe.joinOrderQueue(this);

        // Step 3: Wait for barista to prepare the drink
        drinkLock.lock();
        try {
            while (!isDrinkReady) {
                try {
                    drinkCondition.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        } finally {
            drinkLock.unlock();
        }

        // Drink is ready - customer collects it
        cafe.leaveWaitingArea();

        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": Customer" + id + ": Collected " + drinkType + "!");

        // Step 4: Start tired timer (extra points - tire out after 10 seconds of standing)
        startTiredTimer();

        // Step 5: Find a seat (blocks in standing queue)
        try {
            seatedAtTable = cafe.findSeat(this);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            seatedAtTable = -1;
        }

        if (seatedAtTable == -1) {
            // Customer was tired and left, or couldn't seat
            System.out.println(Thread.currentThread().getName()
                    + ": " + Cafetimer.elapsed()
                    + ": Customer" + id + ": Leaving without sitting down.");
            return;
        }

        // Step 6: Drink the beverage
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": Customer" + id + ": Started sipping " + drinkType
                + " at Table " + seatedAtTable + ".");

        // Show drinking progress
        try {
            Thread.sleep(drinkTimeMs / 2);
            System.out.println(Thread.currentThread().getName()
                    + ": " + Cafetimer.elapsed()
                    + ": Customer" + id + ": Still drinking " + drinkType
                    + "... (halfway)");
            Thread.sleep(drinkTimeMs / 2);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": Customer" + id + ": Finished " + drinkType + ". Delicious!");

        // Step 7: Vacate seat and leave
        cafe.vacateSeat(this, seatedAtTable);

        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": Customer" + id + ": Leaving GoGo Coffee Cafe. Goodbye!");
    }

    /**
     * Called by the barista (on the Barista thread) when the drink is ready.
     * Signals the customer thread which is blocked in drinkCondition.await().
     */
    public void drinkReady(String preparedDrink) {
        drinkLock.lock();
        try {
            this.drinkType    = preparedDrink;
            this.isDrinkReady = true;
            drinkCondition.signal();
        } finally {
            drinkLock.unlock();
        }
    }

    /**
     * Starts a background timer thread that sets 'tired = true' after 10 seconds.
     * Extra points requirement: standing customers leave after getting tired.
     *
     * The timer thread only:
     *   1. Sleeps 10 seconds (simulating patience running out)
     *   2. Sets the volatile 'tired' flag to true
     *   3. Calls cafe.signalStandingQueue() so findSeat()'s Condition.await()
     *      wakes up and checks the tired flag on the next loop iteration.
     *
     * No forbidden primitives used. The customer thread itself decides to leave
     * when it sees tired == true inside findSeat().
     */
    private void startTiredTimer() {
        Thread timerThread = new Thread(() -> {
            try {
                Thread.sleep(10_000); // Customer patience: 10 seconds
                tired = true;
                System.out.println(Thread.currentThread().getName()
                        + ": " + Cafetimer.elapsed()
                        + ": Customer" + id
                        + ": Timer expired - becoming tired of standing!");
                // Wake the customer's findSeat() loop so it can check the tired flag
                cafe.signalStandingQueue();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "Thread-TiredTimer-Customer-" + id);
        timerThread.start();
    }

    // -----------------------------------------------------------------------
    // Getters / Setters
    // -----------------------------------------------------------------------

    public int getId()         { return id; }
    public String getOrder()   { return order; }

    /** Used by PriorityBlockingQueue to order customers by arrival (FIFO). */
    @Override
    public int compareTo(Customer other) {
        return Long.compare(this.arrivalSequence, other.arrivalSequence);
    }

    public long getStandStartTime()              { return standStartTime; }
    public void setStandStartTime(long t)        { this.standStartTime = t; }

    public boolean prefersPrivateTable()         { return prefersPrivateTable; }
    public void setPrefersPrivateTable(boolean b){ this.prefersPrivateTable = b; }
    public long getMaxWaitForPrivateTable()       { return maxWaitForPrivateTable; }

    public boolean isTired()                     { return tired; }
}