package cafemain;

/**
 * CafeMain.java
 * Entry point for the GoGo Coffee Cafe concurrent simulation.
 * Spawns 20 customer threads at random intervals (0, 1, or 2 seconds apart).
 * The cafe closes after all customers have left and all baristas are sleeping.
 */
public class Cafemain {

    public static void main(String[] args) throws InterruptedException {

        System.out.println(Thread.currentThread().getName()
                + ": === GoGo Coffee Cafe Simulation Starting ===");

        // Create the shared cafe instance
        Cafe cafe = new Cafe();

        // Start 3 barista threads
        Barista[] barista = new Barista[3];
        Thread[] baristaThreads = new Thread[3];
        for (int i = 0; i < 3; i++) {
            barista[i] = new Barista(i + 1, cafe);
            baristaThreads[i] = new Thread(barista[i], "Thread-Barista" + (i + 1));
            baristaThreads[i].start();
        }

        // Spawn 20 customer threads at random intervals (0, 1, or 2 seconds)
        Thread[] customerThreads = new Thread[20];
        for (int i = 1; i <= 20; i++) {
            Customer customer = new Customer(i, cafe);
            customerThreads[i - 1] = new Thread(customer, "Thread-Customer-" + i);
            customerThreads[i - 1].start();

            int delay = (int) (Math.random() * 3); // 0, 1, or 2 seconds
            Thread.sleep(delay * 1000);
        }

        // Wait for all customers to finish
        for (Thread t : customerThreads) {
            t.join();
        }

        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": All customers have left. Signalling cafe to close.");

        // Tell cafe to stop accepting customers and let baristas know
        cafe.close();

        // Wait for all baristas to finish
        for (Thread t : baristaThreads) {
            t.join();
        }

        System.out.println(Thread.currentThread().getName()
                + ": " + Cafetimer.elapsed()
                + ": === Cafe is now closed. ===");

        // Print daily summary
        cafe.printDailySummary();
    }
}
