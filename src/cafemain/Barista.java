package cafemain;

public class Barista implements Runnable {

    private final int id;
    private final String name;
    private final Cafe cafe;

    public Barista(int id, Cafe cafe) {
        this.id   = id;
        this.name = "Barista" + id;
        this.cafe = cafe;
    }

    @Override
    public void run() {
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + name + ": Ready for work!");

        // Barista works until cafe closes AND no more customers in queue
        while (cafe.isCafeOpen() || cafe.hasWaitingCustomers()) {

            // Try to get the next customer from the order queue
            Customer customer = cafe.pollOrderQueue();

            if (customer == null) {
                // No customer waiting - sleep until one arrives
                if (!cafe.isCafeOpen()) break;  // cafe closed, exit
                try {
                    cafe.baristaGoSleep(name);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                // After waking, loop back to try again
                continue;
            }

            // Take the order
            String order = customer.getOrder();
            System.out.println(Thread.currentThread().getName()
                    + ": " + Cafetimer.elapsed()
                    + ": " + name + ": Taking order from Customer"
                    + customer.getId() + " - Order: " + order);

            // Prepare the drink
            try {
                switch (order) {
                    case "Cappuccino": prepareCappuccino(customer); break;
                    case "Espresso":   prepareEspresso(customer);   break;
                    case "Juice":      prepareJuice(customer);      break;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                System.out.println(Thread.currentThread().getName()
                        + ": " + Cafetimer.elapsed()
                        + ": " + name + ": Interrupted during preparation.");
            }
        }

        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + name + ": All done. Going home.");
    }

  
    private void prepareCappuccino(Customer customer) throws InterruptedException {
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + name + ": Preparing Cappuccino for Customer"
                + customer.getId() + " (RM9.00)...");

        // Always acquire espresso FIRST then frother - consistent lock ordering prevents deadlock
        cafe.acquireEspressoMachine(name);
        cafe.acquireMilkFrother(name);

        // Simulate preparation time (2 seconds)
        simulateWork(2000, "Cappuccino", customer);

        cafe.releaseMilkFrother(name);
        cafe.releaseEspressoMachine(name);

        drinkReady(customer, "Cappuccino", 9.0);
    }

    /**
     * Prepare an Espresso: requires only the Espresso Machine.
     * Preparation takes 1 second.
     */
    private void prepareEspresso(Customer customer) throws InterruptedException {
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + name + ": Preparing Espresso for Customer"
                + customer.getId() + " (RM6.00)...");

        cafe.acquireEspressoMachine(name);

        simulateWork(1000, "Espresso", customer);

        cafe.releaseEspressoMachine(name);

        drinkReady(customer, "Espresso", 6.0);
    }

    /**
     * Prepare a Juice: requires only the Juice Tap.
     * Preparation takes 1 second.
     */
    private void prepareJuice(Customer customer) throws InterruptedException {
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + name + ": Preparing Juice for Customer"
                + customer.getId() + " (RM7.00)...");

        cafe.acquireJuiceTap(name);

        simulateWork(1000, "Juice", customer);

        cafe.releaseJuiceTap(name);

        drinkReady(customer, "Juice", 7.0);
    }

    /**
     * Simulate drink preparation with progress output.
     * Prints 50% and 100% progress markers so customers can see preparation progress.
     */
    private void simulateWork(long totalMs, String drinkType, Customer customer)
            throws InterruptedException {
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + name + ": " + drinkType
                + " for Customer" + customer.getId() + ": Preparation 0%...");
        Thread.sleep(totalMs / 2);
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + name + ": " + drinkType
                + " for Customer" + customer.getId() + ": Preparation 50%...");
        Thread.sleep(totalMs / 2);
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + name + ": " + drinkType
                + " for Customer" + customer.getId() + ": Preparation 100% - Done!");
    }

    /**
     * Drink is ready - notify the customer and record sale.
     */
    private void drinkReady(Customer customer, String drinkType, double price) {
        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": " + name + ": " + drinkType
                + " for Customer" + customer.getId() + " is done! (RM"
                + String.format("%.2f", price) + " collected)");
        cafe.recordSale(drinkType);
        // Notify the customer their drink is ready
        customer.drinkReady(drinkType);
    }
}
